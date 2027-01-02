package cl.entrenos.messaging;

import cl.entrenos.account.domain.Account;
import cl.entrenos.account.domain.PersonProfile;
import cl.entrenos.account.domain.ReviewDecision;
import cl.entrenos.account.domain.TextSize;
import cl.entrenos.account.persistence.AccountRepository;
import cl.entrenos.activity.domain.Activity;
import cl.entrenos.activity.domain.ActivityEnrollment;
import cl.entrenos.activity.domain.ActivityEnrollmentStatus;
import cl.entrenos.activity.persistence.ActivityEnrollmentRepository;
import cl.entrenos.activity.persistence.ActivityRepository;
import cl.entrenos.messaging.domain.Conversation;
import cl.entrenos.messaging.domain.ConversationMessage;
import cl.entrenos.messaging.persistence.ConversationMessageRepository;
import cl.entrenos.messaging.persistence.ConversationRepository;
import cl.entrenos.messaging.service.ConversationException;
import cl.entrenos.messaging.service.ConversationMessageCleanupService;
import cl.entrenos.messaging.service.ConversationService;
import cl.entrenos.trust.domain.AccountBlock;
import cl.entrenos.trust.domain.Friendship;
import cl.entrenos.trust.persistence.AccountBlockRepository;
import cl.entrenos.trust.persistence.FriendshipRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(ConversationIntegrationTest.TestClockConfiguration.class)
@TestPropertySource(properties = "spring.datasource.url=jdbc:h2:mem:rf22-messaging-test;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE")
class ConversationIntegrationTest {

    private static final Instant BASE = Instant.parse("2026-12-30T12:00:00Z");
    private static final String API = "/api/conversations";

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private JdbcTemplate jdbcTemplate;
    @Autowired private AccountRepository accountRepository;
    @Autowired private ActivityRepository activityRepository;
    @Autowired private ActivityEnrollmentRepository enrollmentRepository;
    @Autowired private FriendshipRepository friendshipRepository;
    @Autowired private AccountBlockRepository accountBlockRepository;
    @Autowired private ConversationRepository conversationRepository;
    @Autowired private ConversationMessageRepository messageRepository;
    @Autowired private ConversationService conversationService;
    @Autowired private ConversationMessageCleanupService cleanupService;
    @Autowired private MutableClock clock;

    @BeforeEach
    void cleanAndSetClock() {
        messageRepository.deleteAllInBatch();
        conversationRepository.deleteAllInBatch();
        enrollmentRepository.deleteAllInBatch();
        activityRepository.deleteAllInBatch();
        friendshipRepository.deleteAllInBatch();
        accountBlockRepository.deleteAllInBatch();
        jdbcTemplate.update("delete from person_profile_interest");
        jdbcTemplate.update("delete from person_profile");
        accountRepository.deleteAllInBatch();
        clock.setInstant(BASE);
    }

    @Test
    void flywayRetainsExactHistoryThroughV21AndCreatesConversationIndexes() {
        List<String> versions = jdbcTemplate.queryForList("""
                select version from flyway_schema_history
                where success = true and version is not null order by installed_rank
                """, String.class);
        assertThat(versions).containsExactly(
                "1", "2", "3", "4", "5", "6", "7", "8", "9", "10",
                "11", "12", "13", "14", "15", "16", "17", "18", "19", "20", "21");
        assertThat(jdbcTemplate.queryForObject("""
                select count(*) from information_schema.table_constraints
                where lower(table_name) = 'conversation' and constraint_type = 'UNIQUE'
                """, Integer.class)).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject("""
                select count(*) from information_schema.indexes
                where lower(table_name) = 'conversation_message'
                  and lower(index_name) in ('ix_conversation_message_order', 'ix_conversation_message_expiry',
                                            'ix_conversation_message_sender_time')
                """, Integer.class)).isEqualTo(3);
    }

    @Test
    void eitherPersonOpensTheSameCanonicalConversationAndConcurrentOpensDoNotDuplicate() throws Exception {
        Account first = person("rf22-pair-a@example.test", "Ana");
        Account second = person("rf22-pair-b@example.test", "Beto");
        activeFriendship(first, second);

        ConversationService.ConversationView firstOpen = conversationService.open(
                first.getEmailNormalized(), second.getId());
        assertThat(conversationService.list(first.getEmailNormalized(), 50)).isEmpty();
        ConversationService.ConversationView secondOpen = conversationService.open(
                second.getEmailNormalized(), first.getId());
        assertThat(secondOpen.id()).isEqualTo(firstOpen.id());

        Account third = person("rf22-pair-c@example.test", "Cata");
        activeFriendship(second, third);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            var left = executor.submit(() -> openAtBarrier(second, third, ready, start));
            var right = executor.submit(() -> openAtBarrier(third, second, ready, start));
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            assertThat(left.get(10, TimeUnit.SECONDS).id())
                    .isEqualTo(right.get(10, TimeUnit.SECONDS).id());
        } finally {
            executor.shutdownNow();
        }
        assertThat(conversationRepository.findAll()).hasSize(2);
    }

    @Test
    void onlyActiveFriendshipOrCurrentSharedConfirmedActivityEnablesSending() {
        Account first = person("rf22-window-a@example.test", "A");
        Account second = person("rf22-window-b@example.test", "B");
        Activity activity = activity(first, BASE.plusSeconds(3_600), 60);
        confirmed(first, activity, OffsetDateTime.ofInstant(BASE.minusSeconds(10), ZoneOffset.UTC));
        confirmed(second, activity, OffsetDateTime.ofInstant(BASE.minusSeconds(10), ZoneOffset.UTC));

        ConversationService.ConversationView opened = conversationService.open(
                first.getEmailNormalized(), second.getId());
        conversationService.send(first.getEmailNormalized(), opened.id(), "antes del inicio");

        clock.setInstant(BASE.plusSeconds(5_400));
        conversationService.send(second.getEmailNormalized(), opened.id(), "durante la actividad");

        Instant scheduledEnd = BASE.plusSeconds(7_200);
        clock.setInstant(scheduledEnd.plusSeconds(3_600));
        jdbcTemplate.update("update activity set status = 'COMPLETED' where id = ?", activity.getId());
        conversationService.send(second.getEmailNormalized(), opened.id(), "dentro de la prórroga");
        clock.setInstant(scheduledEnd.plusSeconds(24 * 60 * 60L).minusSeconds(1));
        conversationService.send(first.getEmailNormalized(), opened.id(), "último segundo permitido");
        clock.setInstant(scheduledEnd.plusSeconds(24 * 60 * 60L));
        assertThatThrownBy(() -> conversationService.send(
                first.getEmailNormalized(), opened.id(), "fuera de ventana"))
                .isInstanceOf(ConversationException.class)
                .extracting("code").isEqualTo("CONVERSATION_NOT_SENDABLE");

        assertThat(conversationService.messages(first.getEmailNormalized(), opened.id(), null, 10)
                .messages()).hasSize(4);
    }

    @Test
    void cancelledEnrollmentAndCancelledActivityDoNotEnableActivityConversationButFriendshipStillDoes() {
        Account first = person("rf22-cancel-a@example.test", "A");
        Account second = person("rf22-cancel-b@example.test", "B");
        Activity activity = activity(first, BASE.plusSeconds(3_600), 60);
        confirmed(first, activity, OffsetDateTime.ofInstant(BASE.minusSeconds(10), ZoneOffset.UTC));
        ActivityEnrollment cancelled = new ActivityEnrollment(second, activity, now().minusSeconds(10));
        cancelled.markCancelled(now());
        enrollmentRepository.saveAndFlush(cancelled);

        assertThatThrownBy(() -> conversationService.open(first.getEmailNormalized(), second.getId()))
                .isInstanceOf(ConversationException.class);

        cancelled.confirmAgain(now().minusSeconds(5));
        enrollmentRepository.saveAndFlush(cancelled);
        ConversationService.ConversationView opened = conversationService.open(
                first.getEmailNormalized(), second.getId());
        conversationService.send(first.getEmailNormalized(), opened.id(), "actividad habilita");
        activity.cancelByCreator();
        activityRepository.saveAndFlush(activity);
        assertThatThrownBy(() -> conversationService.send(
                first.getEmailNormalized(), opened.id(), "actividad cancelada"))
                .isInstanceOf(ConversationException.class);
        assertThat(conversationService.messages(first.getEmailNormalized(), opened.id(), null, 10)
                .messages()).hasSize(1);

        activeFriendship(first, second);
        conversationService.send(first.getEmailNormalized(), opened.id(), "amistad mantiene el acceso");
        assertThat(conversationService.messages(first.getEmailNormalized(), opened.id(), null, 10)
                .messages()).hasSize(2);
    }

    @Test
    void pendingDeclinedAndEndedFriendshipsDoNotEnableConversation() {
        Account first = person("rf22-state-a@example.test", "A");
        Account second = person("rf22-state-b@example.test", "B");
        Friendship pending = friendshipRepository.saveAndFlush(Friendship.request(first, second, now()));
        assertThatThrownBy(() -> conversationService.open(first.getEmailNormalized(), second.getId()))
                .isInstanceOf(ConversationException.class);

        pending.decline(second);
        pending = friendshipRepository.saveAndFlush(pending);
        assertThatThrownBy(() -> conversationService.open(first.getEmailNormalized(), second.getId()))
                .isInstanceOf(ConversationException.class);

        pending.requestAgain(first, now());
        pending.accept(second, now());
        pending.end(first, now());
        friendshipRepository.saveAndFlush(pending);
        assertThatThrownBy(() -> conversationService.open(first.getEmailNormalized(), second.getId()))
                .isInstanceOf(ConversationException.class);
    }

    @Test
    void organizationsAndAdministratorsCannotUseDirectMessaging() {
        Account person = person("rf22-eligibility-person@example.test", "Ana");
        Account organization = Account.pendingOrganization("rf22-eligibility-org@example.test", "hash", now());
        organization.applyOrganizationDecision(ReviewDecision.APPROVE);
        organization = accountRepository.saveAndFlush(organization);
        Account admin = accountRepository.saveAndFlush(
                Account.initialAdmin("rf22-eligibility-admin@example.test", "hash", now()));

        Account finalOrganization = organization;
        assertThatThrownBy(() -> conversationService.open(
                finalOrganization.getEmailNormalized(), person.getId()))
                .isInstanceOf(ConversationException.class)
                .extracting("code").isEqualTo("ACCOUNT_NOT_ELIGIBLE");
        assertThatThrownBy(() -> conversationService.open(
                admin.getEmailNormalized(), person.getId()))
                .isInstanceOf(ConversationException.class)
                .extracting("code").isEqualTo("ACCOUNT_NOT_ELIGIBLE");
    }

    @Test
    void endedFriendshipLeavesExistingConversationReadOnlyAndReadable() {
        Account first = person("rf22-readonly-a@example.test", "A");
        Account second = person("rf22-readonly-b@example.test", "B");
        Friendship friendship = activeFriendship(first, second);
        ConversationService.ConversationView opened = conversationService.open(
                first.getEmailNormalized(), second.getId());
        conversationService.send(first.getEmailNormalized(), opened.id(), "se conserva el historial");

        friendship.end(first, now());
        friendshipRepository.saveAndFlush(friendship);
        assertThat(conversationService.list(first.getEmailNormalized(), 50))
                .singleElement()
                .extracting(ConversationService.ConversationView::state)
                .hasToString("READ_ONLY");
        assertThat(conversationService.messages(first.getEmailNormalized(), opened.id(), null, 10)
                .messages()).extracting(ConversationService.MessageView::text)
                .containsExactly("se conserva el historial");
        assertThatThrownBy(() -> conversationService.send(
                first.getEmailNormalized(), opened.id(), "amistad terminada"))
                .isInstanceOf(ConversationException.class);
    }

    @Test
    void activeBlockInEitherDirectionPreventsNewMessagesButKeepsCurrentHistoryReadable() {
        Account first = person("rf22-block-a@example.test", "A");
        Account second = person("rf22-block-b@example.test", "B");
        activeFriendship(first, second);
        ConversationService.ConversationView opened = conversationService.open(
                first.getEmailNormalized(), second.getId());
        conversationService.send(first.getEmailNormalized(), opened.id(), "historial previo");

        AccountBlock block = AccountBlock.block(second, first, now());
        accountBlockRepository.saveAndFlush(block);
        assertThatThrownBy(() -> conversationService.open(first.getEmailNormalized(), second.getId()))
                .isInstanceOf(ConversationException.class);
        assertThatThrownBy(() -> conversationService.send(
                first.getEmailNormalized(), opened.id(), "no debe persistir"))
                .isInstanceOf(ConversationException.class);
        assertThat(conversationService.messages(first.getEmailNormalized(), opened.id(), null, 10)
                .messages()).extracting(ConversationService.MessageView::text)
                .containsExactly("historial previo");

        Account third = person("rf22-block-c@example.test", "C");
        Account fourth = person("rf22-block-d@example.test", "D");
        activeFriendship(third, fourth);
        ConversationService.ConversationView other = conversationService.open(
                third.getEmailNormalized(), fourth.getId());
        accountBlockRepository.saveAndFlush(AccountBlock.block(third, fourth, now()));
        assertThatThrownBy(() -> conversationService.open(third.getEmailNormalized(), fourth.getId()))
                .isInstanceOf(ConversationException.class);
        assertThatThrownBy(() -> conversationService.send(
                fourth.getEmailNormalized(), other.id(), "bloqueo en sentido opuesto"))
                .isInstanceOf(ConversationException.class);
    }

    @Test
    void protectedApiRequiresAuthenticationAndCsrfAndUsesNoStore() throws Exception {
        Account first = person("rf22-http-a@example.test", "Ana");
        Account second = person("rf22-http-b@example.test", "Beto");
        activeFriendship(first, second);

        mockMvc.perform(get(API))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")));
        String openBody = objectMapper.writeValueAsString(new OpenRequest(second.getId()));
        mockMvc.perform(post(API).with(user(first.getEmailNormalized()).roles("PERSON"))
                        .contentType(MediaType.APPLICATION_JSON).content(openBody))
                .andExpect(status().isForbidden());

        String response = mockMvc.perform(post(API)
                        .with(user(first.getEmailNormalized()).roles("PERSON")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(openBody))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")))
                .andReturn().getResponse().getContentAsString();
        UUID conversationId = UUID.fromString(objectMapper.readTree(response).get("id").asText());
        ConversationService.MessageView sent = conversationService.send(
                first.getEmailNormalized(), conversationId, "texto privado");

        mockMvc.perform(get(API + "/" + conversationId + "/messages")
                        .with(user(first.getEmailNormalized()).roles("PERSON")))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")))
                .andExpect(jsonPath("$.messages[0].text").value("texto privado"));
        mockMvc.perform(get(API).with(user(first.getEmailNormalized()).roles("PERSON")))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content()
                        .string(org.hamcrest.Matchers.allOf(
                                org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("texto privado")),
                                org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString(first.getEmailNormalized())),
                                org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("apoyo privado")))));
        mockMvc.perform(post(API + "/" + conversationId + "/messages")
                        .with(user(first.getEmailNormalized()).roles("PERSON")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new SendRequest("respuesta"))))
                .andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")));
        assertThat(sent.text()).isEqualTo("texto privado");
    }

    @Test
    void outsiderCannotEnumerateOrReadConversationAndErrorsDoNotEchoMessageBody() throws Exception {
        Account first = person("rf22-private-a@example.test", "Ana");
        Account second = person("rf22-private-b@example.test", "Beto");
        Account outsider = person("rf22-private-outsider@example.test", "Cata");
        activeFriendship(first, second);
        ConversationService.ConversationView opened = conversationService.open(
                first.getEmailNormalized(), second.getId());
        String privateText = "texto que no debe aparecer en errores";
        conversationService.send(first.getEmailNormalized(), opened.id(), privateText);

        mockMvc.perform(get(API + "/" + opened.id() + "/messages")
                        .with(user(outsider.getEmailNormalized()).roles("PERSON")))
                .andExpect(status().isNotFound())
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content()
                        .string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString(privateText))));
        mockMvc.perform(post(API + "/" + opened.id() + "/messages")
                        .with(user(outsider.getEmailNormalized()).roles("PERSON")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new SendRequest(privateText))))
                .andExpect(status().isNotFound())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content()
                        .string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString(privateText))));
        assertThatThrownBy(() -> conversationService.open(
                outsider.getEmailNormalized(), second.getId()))
                .isInstanceOf(ConversationException.class)
                .extracting("code").isEqualTo("CONVERSATION_NOT_SENDABLE");
    }

    @Test
    void messageTextUsesUnicodeCodePointsAndRejectsBlankOrOverLimit() throws Exception {
        Account first = person("rf22-text-a@example.test", "Ana");
        Account second = person("rf22-text-b@example.test", "Beto");
        activeFriendship(first, second);
        ConversationService.ConversationView opened = conversationService.open(
                first.getEmailNormalized(), second.getId());
        String unicode = "Hola 👋\n¿Cómo estás?";
        assertThat(conversationService.send(first.getEmailNormalized(), opened.id(), unicode).text())
                .isEqualTo(unicode);

        String maxCodePoints = "🙂".repeat(2_000);
        assertThat(maxCodePoints.codePointCount(0, maxCodePoints.length())).isEqualTo(2_000);
        assertThat(conversationService.send(first.getEmailNormalized(), opened.id(), maxCodePoints).text())
                .isEqualTo(maxCodePoints);

        String overLimit = "🙂".repeat(2_001);
        mockMvc.perform(post(API + "/" + opened.id() + "/messages")
                        .with(user(first.getEmailNormalized()).roles("PERSON")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new SendRequest(overLimit))))
                .andExpect(status().isBadRequest())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content()
                        .string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString(overLimit))));
        assertThatThrownBy(() -> conversationService.send(first.getEmailNormalized(), opened.id(), "  \n \t"))
                .isInstanceOf(ConversationException.class);
    }

    @Test
    void messagesExpireAtExactInstantAndCleanupPurgesOnlyExpiredRowsRepeatedly() throws Exception {
        Account first = person("rf22-expiry-a@example.test", "Ana");
        Account second = person("rf22-expiry-b@example.test", "Beto");
        activeFriendship(first, second);
        ConversationService.ConversationView opened = conversationService.open(
                first.getEmailNormalized(), second.getId());
        conversationService.send(first.getEmailNormalized(), opened.id(), "vence primero");
        OffsetDateTime expiry = now().plusDays(14);

        clock.setInstant(expiry.toInstant().minusNanos(1_000));
        assertThat(conversationService.messages(first.getEmailNormalized(), opened.id(), null, 10)
                .messages()).hasSize(1);
        clock.setInstant(expiry.toInstant());
        conversationService.send(second.getEmailNormalized(), opened.id(), "sigue vigente");
        ConversationService.MessagePage atExpiry = conversationService.messages(
                first.getEmailNormalized(), opened.id(), null, 10);
        assertThat(atExpiry.messages()).extracting(ConversationService.MessageView::text)
                .containsExactly("sigue vigente");
        assertThat(messageRepository.count()).isEqualTo(2);

        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch ready = new CountDownLatch(2);
            CountDownLatch start = new CountDownLatch(1);
            var firstWorker = executor.submit(() -> cleanupAtBarrier(ready, start));
            var secondWorker = executor.submit(() -> cleanupAtBarrier(ready, start));
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            assertThat(firstWorker.get(10, TimeUnit.SECONDS) + secondWorker.get(10, TimeUnit.SECONDS))
                    .isEqualTo(1);
        } finally {
            executor.shutdownNow();
        }
        assertThat(cleanupService.deleteExpiredBatch()).isZero();
        assertThat(messageRepository.count()).isEqualTo(1);
        assertThat(conversationService.list(first.getEmailNormalized(), 50))
                .extracting(ConversationService.ConversationView::id)
                .containsExactly(opened.id());

        clock.setInstant(expiry.toInstant().plusSeconds(ConversationMessage.RETENTION_DAYS * 24L * 60 * 60));
        assertThat(conversationService.list(first.getEmailNormalized(), 50)).isEmpty();
        assertThat(conversationService.messages(first.getEmailNormalized(), opened.id(), null, 10)
                .messages()).isEmpty();
        assertThat(cleanupService.deleteExpiredBatch()).isEqualTo(1);
        assertThat(cleanupService.deleteExpiredBatch()).isZero();
        assertThat(messageRepository.count()).isZero();
        assertThat(conversationRepository.findById(opened.id())).isPresent();
        assertThat(conversationService.list(first.getEmailNormalized(), 50)).isEmpty();

        ConversationService.ConversationView reopened = conversationService.open(
                first.getEmailNormalized(), second.getId());
        assertThat(reopened.id()).isEqualTo(opened.id());
        assertThat(conversationService.send(first.getEmailNormalized(), reopened.id(), "nuevo mensaje tras limpieza")
                .text()).isEqualTo("nuevo mensaje tras limpieza");
        assertThat(conversationService.list(first.getEmailNormalized(), 50))
                .extracting(ConversationService.ConversationView::id)
                .containsExactly(opened.id());
    }

    @Test
    void rollingLimitIsSharedAcrossConversationsAndReturnsRetryAfter() throws Exception {
        Account first = person("rf22-limit-a@example.test", "Ana");
        Account second = person("rf22-limit-b@example.test", "Beto");
        Account third = person("rf22-limit-c@example.test", "Cata");
        activeFriendship(first, second);
        activeFriendship(first, third);
        ConversationService.ConversationView firstChat = conversationService.open(
                first.getEmailNormalized(), second.getId());
        ConversationService.ConversationView secondChat = conversationService.open(
                first.getEmailNormalized(), third.getId());
        for (int index = 0; index < 15; index++) {
            ConversationService.ConversationView chat = index % 2 == 0 ? firstChat : secondChat;
            if (index == 14) {
                assertThatThrownBy(() -> conversationService.send(
                        first.getEmailNormalized(), chat.id(), "  \n "))
                        .isInstanceOf(ConversationException.class);
            }
            conversationService.send(first.getEmailNormalized(), chat.id(), "mensaje " + index);
        }

        mockMvc.perform(post(API + "/" + firstChat.id() + "/messages")
                        .with(user(first.getEmailNormalized()).roles("PERSON")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new SendRequest("decimosexto"))))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", "60"))
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content()
                        .string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("decimosexto"))));
        assertThat(messageRepository.count()).isEqualTo(15);

        mockMvc.perform(get(API + "/" + firstChat.id() + "/messages")
                        .with(user(first.getEmailNormalized()).roles("PERSON")))
                .andExpect(status().isOk());
        clock.setInstant(BASE.plusSeconds(60));
        assertThat(conversationService.send(first.getEmailNormalized(), firstChat.id(), "cuota liberada").text())
                .isEqualTo("cuota liberada");
    }

    @Test
    void messageCursorIsStableAndConversationListHasNoContentPreview() {
        Account first = person("rf22-cursor-a@example.test", "Ana");
        Account second = person("rf22-cursor-b@example.test", "Beto");
        activeFriendship(first, second);
        ConversationService.ConversationView opened = conversationService.open(
                first.getEmailNormalized(), second.getId());
        conversationService.send(first.getEmailNormalized(), opened.id(), "uno");
        clock.setInstant(BASE.plusSeconds(1));
        conversationService.send(second.getEmailNormalized(), opened.id(), "dos");
        clock.setInstant(BASE.plusSeconds(2));
        conversationService.send(first.getEmailNormalized(), opened.id(), "tres");

        ConversationService.MessagePage firstPage = conversationService.messages(
                first.getEmailNormalized(), opened.id(), null, 2);
        assertThat(firstPage.messages()).extracting(ConversationService.MessageView::text)
                .containsExactly("tres", "dos");
        assertThat(firstPage.nextCursor()).isNotBlank();
        ConversationService.MessagePage lastPage = conversationService.messages(
                first.getEmailNormalized(), opened.id(), firstPage.nextCursor(), 2);
        assertThat(lastPage.messages()).extracting(ConversationService.MessageView::text)
                .containsExactly("uno");
        assertThat(lastPage.nextCursor()).isNull();

        ConversationService.ConversationView listed = conversationService.list(first.getEmailNormalized(), 50)
                .getFirst();
        assertThat(listed.id()).isEqualTo(opened.id());
        assertThat(listed.otherPerson().displayName()).isEqualTo("Beto");
        assertThat(listed.latestMessageAt()).isEqualTo(now());
    }

    private ConversationService.ConversationView openAtBarrier(
            Account requester, Account other, CountDownLatch ready, CountDownLatch start) throws Exception {
        ready.countDown();
        if (!start.await(5, TimeUnit.SECONDS)) {
            throw new IllegalStateException("No se liberó la barrera concurrente.");
        }
        return conversationService.open(requester.getEmailNormalized(), other.getId());
    }

    private Account person(String email, String displayName) {
        OffsetDateTime now = now();
        Account account = Account.pendingPerson(email, "test-password-hash", now);
        account.applyAdminDecision(ReviewDecision.APPROVE, now);
        account.markEmailVerified(now);
        account.attachPersonProfile(new PersonProfile(
                displayName, 1990, null, "Temuco", Set.of("lectura"), TextSize.STANDARD, "apoyo privado"));
        return accountRepository.saveAndFlush(account);
    }

    private int cleanupAtBarrier(CountDownLatch ready, CountDownLatch start) throws Exception {
        ready.countDown();
        if (!start.await(5, TimeUnit.SECONDS)) {
            throw new IllegalStateException("No se liberó la barrera de limpieza.");
        }
        return cleanupService.deleteExpiredBatch();
    }

    private Friendship activeFriendship(Account first, Account second) {
        Friendship friendship = friendshipRepository.saveAndFlush(Friendship.request(first, second, now()));
        friendship.accept(second, now());
        return friendshipRepository.saveAndFlush(friendship);
    }

    private Activity activity(Account creator, Instant startsAt, int durationMinutes) {
        return activityRepository.saveAndFlush(new Activity(
                creator,
                "Actividad RF-22",
                "Socialización",
                null,
                OffsetDateTime.ofInstant(startsAt, ZoneOffset.UTC),
                durationMinutes,
                10,
                "Temuco",
                Set.of(),
                now().minusMinutes(1)));
    }

    private void confirmed(Account person, Activity activity, OffsetDateTime registeredAt) {
        enrollmentRepository.saveAndFlush(new ActivityEnrollment(person, activity, registeredAt));
    }

    private OffsetDateTime now() {
        return OffsetDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
    }

    private record OpenRequest(UUID otherPersonAccountId) {
    }

    private record SendRequest(String text) {
        @Override
        public String toString() {
            return "SendRequest[text=<redacted>]";
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class TestClockConfiguration {
        @Bean
        @Primary
        MutableClock conversationIntegrationClock() {
            return new MutableClock(BASE);
        }
    }

    static final class MutableClock extends Clock {
        private final AtomicReference<Instant> current;
        private final ZoneId zone;

        MutableClock(Instant initial) {
            this(new AtomicReference<>(initial), ZoneOffset.UTC);
        }

        private MutableClock(AtomicReference<Instant> current, ZoneId zone) {
            this.current = current;
            this.zone = zone;
        }

        void setInstant(Instant instant) {
            current.set(instant);
        }

        @Override public ZoneId getZone() { return zone; }
        @Override public Clock withZone(ZoneId requestedZone) { return new MutableClock(current, requestedZone); }
        @Override public Instant instant() { return current.get(); }
    }
}
