package cl.entrenos.messaging.service;

import cl.entrenos.account.domain.Account;
import cl.entrenos.account.persistence.AccountRepository;
import cl.entrenos.account.service.EmailAddressNormalizer;
import cl.entrenos.messaging.domain.Conversation;
import cl.entrenos.messaging.domain.ConversationMessage;
import cl.entrenos.messaging.persistence.ConversationMessageRepository;
import cl.entrenos.messaging.persistence.ConversationRepository;
import cl.entrenos.messaging.persistence.ConversationSummaryProjection;
import cl.entrenos.trust.service.TrustAccessPolicy;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ConversationService {

    public static final int DEFAULT_PAGE_SIZE = 50;
    public static final int MAX_PAGE_SIZE = 100;
    public static final int MAX_MESSAGE_CODE_POINTS = 2_000;
    public static final int MESSAGE_RATE_LIMIT = 15;
    public static final long MESSAGE_RATE_WINDOW_SECONDS = 60;

    private final AccountRepository accountRepository;
    private final ConversationRepository conversationRepository;
    private final ConversationMessageRepository messageRepository;
    private final ConversationAccessPolicy accessPolicy;
    private final TrustAccessPolicy accountPolicy;
    private final Clock clock;

    public ConversationService(
            AccountRepository accountRepository,
            ConversationRepository conversationRepository,
            ConversationMessageRepository messageRepository,
            ConversationAccessPolicy accessPolicy,
            TrustAccessPolicy accountPolicy,
            Clock clock) {
        this.accountRepository = accountRepository;
        this.conversationRepository = conversationRepository;
        this.messageRepository = messageRepository;
        this.accessPolicy = accessPolicy;
        this.accountPolicy = accountPolicy;
        this.clock = clock;
    }

    @Transactional
    public ConversationView open(String authenticatedEmail, UUID otherPersonId) {
        Account requester = requireEligiblePerson(authenticatedEmail);
        if (otherPersonId == null || requester.getId().equals(otherPersonId)) {
            throw ConversationException.invalidRequest();
        }

        Participants participants = lockEligibleParticipants(requester.getId(), otherPersonId);
        if (accessPolicy.hasActiveBlock(participants.first().getId(), participants.second().getId())) {
            throw ConversationException.unavailable();
        }

        Conversation existing = conversationRepository.findByPersonOne_IdAndPersonTwo_Id(
                        participants.first().getId(), participants.second().getId())
                .orElse(null);
        if (existing != null) {
            return toView(existing, requester.getId(), nowUtc());
        }

        OffsetDateTime now = nowUtc();
        if (!accessPolicy.canSend(participants.first().getId(), participants.second().getId(), now, true)) {
            throw ConversationException.unavailable();
        }

        Conversation created = conversationRepository.saveAndFlush(
                Conversation.direct(participants.first(), participants.second(), now));
        return toView(created, requester.getId(), now);
    }

    @Transactional(readOnly = true)
    public List<ConversationView> list(String authenticatedEmail, int limit) {
        if (limit < 1 || limit > MAX_PAGE_SIZE) {
            throw ConversationException.invalidRequest();
        }
        Account requester = requireEligiblePerson(authenticatedEmail);
        OffsetDateTime now = nowUtc();
        List<ConversationSummaryProjection> rows = conversationRepository.findRecentWithCurrentMessages(
                requester.getId(), now, PageRequest.of(0, limit));
        Map<UUID, Account> otherPeople = new HashMap<>();
        accountRepository.findAllById(rows.stream().map(ConversationSummaryProjection::getOtherAccountId).toList())
                .forEach(person -> otherPeople.put(person.getId(), person));

        return rows.stream()
                .map(row -> {
                    Account other = otherPeople.get(row.getOtherAccountId());
                    boolean canSend = other != null
                            && accountPolicy.isEligiblePerson(other)
                            && accessPolicy.canSend(requester.getId(), row.getOtherAccountId(), now, false);
                    return new ConversationView(
                            row.getConversationId(),
                            new PersonSummary(row.getOtherAccountId(), row.getOtherDisplayName()),
                            row.getLatestMessageAt(),
                            canSend ? ConversationState.SENDABLE : ConversationState.READ_ONLY);
                })
                .toList();
    }

    @Transactional(readOnly = true)
    public MessagePage messages(
            String authenticatedEmail,
            UUID conversationId,
            String cursorToken,
            int limit) {
        if (conversationId == null || limit < 1 || limit > MAX_PAGE_SIZE) {
            throw ConversationException.invalidRequest();
        }
        Account requester = requireEligiblePerson(authenticatedEmail);
        Conversation conversation = requireParticipantConversation(conversationId, requester.getId());
        OffsetDateTime now = nowUtc();
        Cursor cursor = cursorToken == null || cursorToken.isBlank() ? null : decodeCursor(cursorToken);
        PageRequest pageRequest = PageRequest.of(0, limit + 1);
        List<ConversationMessage> fetched = cursor == null
                ? messageRepository.findCurrentFirstPage(conversation.getId(), now, pageRequest)
                : messageRepository.findCurrentAfterCursor(
                        conversation.getId(), now, cursor.sentAt(), cursor.messageId(), pageRequest);

        boolean hasMore = fetched.size() > limit;
        List<ConversationMessage> page = hasMore ? fetched.subList(0, limit) : fetched;
        String nextCursor = hasMore ? encodeCursor(page.getLast()) : null;
        List<MessageView> views = page.stream().map(ConversationService::toMessageView).toList();
        return new MessagePage(views, nextCursor, limit);
    }

    @Transactional
    public MessageView send(String authenticatedEmail, UUID conversationId, String requestedText) {
        Account requester = requireEligiblePerson(authenticatedEmail);
        String text = validateAndNormalizeText(requestedText);
        if (conversationId == null) {
            throw ConversationException.notFound();
        }

        Conversation preview = conversationRepository.findById(conversationId)
                .orElseThrow(ConversationException::notFound);
        if (!preview.includes(requester.getId())) {
            throw ConversationException.notFound();
        }

        Participants participants = lockEligibleParticipants(
                preview.getPersonOne().getId(), preview.getPersonTwo().getId());
        Conversation conversation = conversationRepository.findByIdForUpdate(conversationId)
                .orElseThrow(ConversationException::notFound);
        if (!conversation.includes(requester.getId())
                || !conversation.getPersonOne().getId().equals(participants.first().getId())
                || !conversation.getPersonTwo().getId().equals(participants.second().getId())) {
            throw ConversationException.notFound();
        }

        OffsetDateTime now = nowUtc();
        if (!accessPolicy.canSend(participants.first().getId(), participants.second().getId(), now, true)) {
            throw ConversationException.unavailable();
        }

        OffsetDateTime windowStart = now.minusSeconds(MESSAGE_RATE_WINDOW_SECONDS);
        long count = messageRepository.countSentAfter(requester.getId(), windowStart);
        if (count >= MESSAGE_RATE_LIMIT) {
            OffsetDateTime nextAllowed = messageRepository.findOldestSentAfter(requester.getId(), windowStart)
                    .orElseThrow(ConversationException::invalidRequest)
                    .plusSeconds(MESSAGE_RATE_WINDOW_SECONDS);
            long remainingNanos = Math.max(0, Duration.between(now, nextAllowed).toNanos());
            long retryAfter = Math.max(1, (remainingNanos + 999_999_999L) / 1_000_000_000L);
            throw ConversationException.rateLimited(retryAfter);
        }

        ConversationMessage message = messageRepository.saveAndFlush(
                ConversationMessage.send(conversation, participants.byId(requester.getId()), text, now));
        return toMessageView(message);
    }

    private Account requireEligiblePerson(String authenticatedEmail) {
        if (authenticatedEmail == null || authenticatedEmail.isBlank()) {
            throw ConversationException.ineligibleAccount();
        }
        return accountRepository.findByEmailNormalized(EmailAddressNormalizer.normalize(authenticatedEmail))
                .filter(accountPolicy::isEligiblePerson)
                .orElseThrow(ConversationException::ineligibleAccount);
    }

    private Participants lockEligibleParticipants(UUID firstId, UUID secondId) {
        if (firstId == null || secondId == null || firstId.equals(secondId)) {
            throw ConversationException.notFound();
        }
        UUID lowerId = firstId.compareTo(secondId) < 0 ? firstId : secondId;
        UUID higherId = lowerId.equals(firstId) ? secondId : firstId;
        Account first = accountRepository.findByIdForUpdate(lowerId)
                .orElseThrow(ConversationException::notFound);
        Account second = accountRepository.findByIdForUpdate(higherId)
                .orElseThrow(ConversationException::notFound);
        if (!accountPolicy.isEligiblePerson(first) || !accountPolicy.isEligiblePerson(second)) {
            throw ConversationException.notFound();
        }
        return new Participants(first, second);
    }

    private Conversation requireParticipantConversation(UUID conversationId, UUID personId) {
        Conversation conversation = conversationRepository.findById(conversationId)
                .orElseThrow(ConversationException::notFound);
        if (!conversation.includes(personId)) {
            throw ConversationException.notFound();
        }
        return conversation;
    }

    private ConversationView toView(Conversation conversation, UUID requesterId, OffsetDateTime now) {
        Account other = conversation.otherPerson(requesterId);
        boolean canSend = accountPolicy.isEligiblePerson(other)
                && accessPolicy.canSend(requesterId, other.getId(), now, false);
        String displayName = other.getPersonProfile() == null
                ? null
                : other.getPersonProfile().getDisplayName();
        return new ConversationView(
                conversation.getId(),
                new PersonSummary(other.getId(), displayName),
                null,
                canSend ? ConversationState.SENDABLE : ConversationState.READ_ONLY);
    }

    private OffsetDateTime nowUtc() {
        return OffsetDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
    }

    private static String validateAndNormalizeText(String requestedText) {
        if (requestedText == null) {
            throw ConversationException.invalidRequest();
        }
        String text = requestedText.replace("\r\n", "\n").replace('\r', '\n');
        if (text.isBlank() || text.codePointCount(0, text.length()) > MAX_MESSAGE_CODE_POINTS) {
            throw ConversationException.invalidRequest();
        }
        for (int offset = 0; offset < text.length();) {
            int codePoint = text.codePointAt(offset);
            if (Character.isISOControl(codePoint) && codePoint != '\n' && codePoint != '\t') {
                throw ConversationException.invalidRequest();
            }
            offset += Character.charCount(codePoint);
        }
        return text;
    }

    private static String encodeCursor(ConversationMessage message) {
        String value = message.getSentAt().toInstant() + "|" + message.getId();
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString(value.getBytes(StandardCharsets.UTF_8));
    }

    private static Cursor decodeCursor(String token) {
        try {
            String value = new String(Base64.getUrlDecoder().decode(token), StandardCharsets.UTF_8);
            int separator = value.lastIndexOf('|');
            if (separator <= 0 || separator == value.length() - 1) {
                throw ConversationException.invalidRequest();
            }
            OffsetDateTime sentAt = java.time.Instant.parse(value.substring(0, separator))
                    .atOffset(ZoneOffset.UTC);
            UUID messageId = UUID.fromString(value.substring(separator + 1));
            return new Cursor(sentAt, messageId);
        } catch (IllegalArgumentException exception) {
            throw ConversationException.invalidRequest();
        }
    }

    private static MessageView toMessageView(ConversationMessage message) {
        return new MessageView(
                message.getId(),
                message.getSender().getId(),
                message.getBody(),
                message.getSentAt(),
                message.getExpiresAt());
    }

    public enum ConversationState {
        SENDABLE,
        READ_ONLY
    }

    public record PersonSummary(UUID accountId, String displayName) {
    }

    public record ConversationView(
            UUID id,
            PersonSummary otherPerson,
            OffsetDateTime latestMessageAt,
            ConversationState state) {
    }

    public record MessagePage(List<MessageView> messages, String nextCursor, int limit) {
        public MessagePage {
            messages = List.copyOf(messages);
        }
    }

    public record MessageView(
            UUID id,
            UUID senderAccountId,
            String text,
            OffsetDateTime sentAt,
            OffsetDateTime expiresAt) {
        @Override
        public String toString() {
            return "MessageView[id=" + id
                    + ", senderAccountId=" + senderAccountId
                    + ", sentAt=" + sentAt
                    + ", expiresAt=" + expiresAt
                    + ", text=<redacted>]";
        }
    }

    private record Cursor(OffsetDateTime sentAt, UUID messageId) {
    }

    private record Participants(Account first, Account second) {
        Account byId(UUID id) {
            if (first.getId().equals(id)) {
                return first;
            }
            if (second.getId().equals(id)) {
                return second;
            }
            throw ConversationException.notFound();
        }
    }
}
