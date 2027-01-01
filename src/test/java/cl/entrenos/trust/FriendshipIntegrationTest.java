package cl.entrenos.trust;

import cl.entrenos.account.domain.Account;
import cl.entrenos.account.domain.PersonProfile;
import cl.entrenos.account.domain.ReviewDecision;
import cl.entrenos.account.domain.TextSize;
import cl.entrenos.account.persistence.AccountRepository;
import cl.entrenos.plan.domain.GoalProgressEventType;
import cl.entrenos.plan.event.FriendshipAcceptedEvent;
import cl.entrenos.plan.persistence.GoalProgressEventRepository;
import cl.entrenos.trust.domain.AccountBlock;
import cl.entrenos.trust.domain.FriendshipState;
import cl.entrenos.trust.persistence.AccountBlockRepository;
import cl.entrenos.trust.persistence.FriendshipRepository;
import cl.entrenos.trust.service.FriendshipService;
import cl.entrenos.trust.web.FriendshipController;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.event.EventListener;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(FriendshipIntegrationTest.FriendshipTestConfiguration.class)
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:rf20-friendship-flow-test;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE"
})
class FriendshipIntegrationTest {

    private static final Instant BASE =
            Instant.parse("2026-12-31T12:00:00Z");
    private static final String PASSWORD = "ClavePrueba2026!";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private AccountRepository accountRepository;

    @Autowired
    private FriendshipRepository friendshipRepository;

    @Autowired
    private AccountBlockRepository accountBlockRepository;

    @Autowired
    private GoalProgressEventRepository progressRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private FriendshipService friendshipService;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private Clock clock;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private FriendshipEventProbe eventProbe;

    private Account requester;
    private Account recipient;
    private Account outsider;

    @BeforeEach
    void setUp() {
        eventProbe.reset();
        requester = createEligiblePerson("Solicitante");
        recipient = createEligiblePerson("Destinataria");
        outsider = createEligiblePerson("Persona externa");
    }

    @Test
    void acceptedRequestPublishesEventInsideTransactionAndAddsProgressOnce()
            throws Exception {

        UUID friendshipId = createRequest(requester, recipient);

        assertThat(eventProbe.count()).isZero();

        mockMvc.perform(get("/api/friendships/requests")
                        .with(user(requester.getEmailNormalized()).roles("PERSON")))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$").isEmpty());

        MvcResult incomingResult = mockMvc.perform(
                        get("/api/friendships/requests")
                                .with(user(recipient.getEmailNormalized())
                                        .roles("PERSON")))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$[0].id").value(friendshipId.toString()))
                .andExpect(jsonPath("$[0].requesterDisplayName")
                        .value("Solicitante"))
                .andReturn();

        JsonNode incomingRequests = objectMapper.readTree(
                incomingResult.getResponse().getContentAsByteArray());
        assertThat(incomingRequests).hasSize(1);
        assertThat(incomingRequests.get(0)).hasSize(3);
        assertThat(incomingRequests.get(0).has("id")).isTrue();
        assertThat(incomingRequests.get(0).has("requesterDisplayName")).isTrue();
        assertThat(incomingRequests.get(0).has("createdAt")).isTrue();
        assertThat(OffsetDateTime.parse(
                incomingRequests.get(0).get("createdAt").asText()).toInstant())
                .isEqualTo(BASE);
        UUID returnedFriendshipId = UUID.fromString(
                incomingRequests.get(0).get("id").asText());

        mockMvc.perform(get("/api/friendships/requests")
                        .with(user(outsider.getEmailNormalized()).roles("PERSON")))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$").isEmpty());

        decide(recipient, returnedFriendshipId, "ACCEPT")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("ACTIVE"));

        assertThat(eventProbe.count()).isEqualTo(1);
        assertThat(eventProbe.wasLastEventInTransaction()).isTrue();
        assertThat(friendshipRepository.findById(friendshipId)
                .orElseThrow().getState()).isEqualTo(FriendshipState.ACTIVE);
        assertProgressForBothExactlyOnce();

        decide(recipient, friendshipId, "ACCEPT")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("ACTIVE"));

        assertThat(eventProbe.count()).isEqualTo(1);
        assertProgressForBothExactlyOnce();

        mockMvc.perform(get("/api/friendships/requests")
                        .with(user(recipient.getEmailNormalized()).roles("PERSON")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isEmpty());
    }

    @Test
    void requesterAndNonParticipantCannotAcceptPendingRequest()
            throws Exception {

        UUID friendshipId = createRequest(requester, recipient);

        decide(requester, friendshipId, "ACCEPT")
                .andExpect(status().isForbidden());
        decide(outsider, friendshipId, "ACCEPT")
                .andExpect(status().isForbidden());

        assertThat(friendshipRepository.findById(friendshipId)
                .orElseThrow().getState()).isEqualTo(FriendshipState.PENDING);
        assertThat(eventProbe.count()).isZero();

        assertNoFriendshipProgress(requester, recipient);
    }

    @Test
    void declinedRequestCannotLaterBeAccepted()
            throws Exception {

        UUID friendshipId = createRequest(requester, recipient);

        decide(recipient, friendshipId, "DECLINE")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("DECLINED"));
        mockMvc.perform(get("/api/friendships/requests")
                        .with(user(recipient.getEmailNormalized()).roles("PERSON")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isEmpty());
        decide(recipient, friendshipId, "ACCEPT")
                .andExpect(status().isConflict());

        assertThat(friendshipRepository.findById(friendshipId)
                .orElseThrow().getState()).isEqualTo(FriendshipState.DECLINED);
        assertThat(eventProbe.count()).isZero();
        assertNoFriendshipProgress(requester, recipient);
    }

    @Test
    void acceptanceRollsBackFriendshipAndProgressTogether()
            throws Exception {

        UUID friendshipId = createRequest(requester, recipient);
        TransactionTemplate transaction =
                new TransactionTemplate(transactionManager);

        transaction.executeWithoutResult(status -> {
            friendshipService.decide(
                    recipient.getEmailNormalized(),
                    friendshipId,
                    FriendshipService.FriendshipDecision.ACCEPT);
            status.setRollbackOnly();
        });

        assertThat(eventProbe.count()).isEqualTo(1);
        assertThat(eventProbe.wasLastEventInTransaction()).isTrue();
        assertThat(friendshipRepository.findById(friendshipId)
                .orElseThrow().getState()).isEqualTo(FriendshipState.PENDING);
        assertThat(progressRepository.countByPerson_IdAndEventType(
                requester.getId(),
                GoalProgressEventType.FRIENDSHIP_ACCEPTED)).isZero();
        assertThat(progressRepository.countByPerson_IdAndEventType(
                recipient.getId(),
                GoalProgressEventType.FRIENDSHIP_ACCEPTED)).isZero();
    }

    @Test
    void onlyEligiblePersonalAccountsCanCreateOrAcceptFriendships()
            throws Exception {

        Account pendingPerson = createPendingPerson();
        mockMvc.perform(post("/api/friendships/requests")
                        .with(user(requester.getEmailNormalized()).roles("PERSON"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(
                                new FriendshipController.FriendshipRequest(
                                        pendingPerson.getId()))))
                .andExpect(status().isForbidden());

        Account organization = createActiveOrganization();
        requestFrom(requester, organization)
                .andExpect(status().isForbidden());

        assertThat(findFriendship(requester, pendingPerson)).isEmpty();
        assertThat(findFriendship(requester, organization)).isEmpty();
        mockMvc.perform(get("/api/friendships/requests")
                        .with(user(pendingPerson.getEmailNormalized()).roles("PERSON")))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/friendships/requests")
                        .with(user(organization.getEmailNormalized()).roles("ORGANIZATION")))
                .andExpect(status().isForbidden());
        assertThat(eventProbe.count()).isZero();
    }

    @Test
    void invalidFriendshipRequestsDoNotPersistOrPublishEvents()
            throws Exception {

        mockMvc.perform(post("/api/friendships/requests")
                        .with(user(requester.getEmailNormalized()).roles("PERSON"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"recipientId\":null}"))
                .andExpect(status().isBadRequest());

        requestFrom(requester, requester)
                .andExpect(status().isBadRequest());
        Account missingRecipient = newAccountReference();
        requestFrom(requester, missingRecipient)
                .andExpect(status().isNotFound());

        assertThat(findFriendship(requester, recipient)).isEmpty();
        assertThat(findFriendship(requester, missingRecipient)).isEmpty();
        assertThat(eventProbe.count()).isZero();
    }

    @Test
    void bothPeopleMustRemainEligibleAtAcceptance()
            throws Exception {

        UUID friendshipId = createRequest(requester, recipient);
        jdbcTemplate.update(
                "UPDATE account SET status = 'REJECTED' WHERE id = ?",
                recipient.getId());

        decide(recipient, friendshipId, "ACCEPT")
                .andExpect(status().isForbidden());

        assertThat(friendshipRepository.findById(friendshipId)
                .orElseThrow().getState()).isEqualTo(FriendshipState.PENDING);
        assertThat(eventProbe.count()).isZero();

        assertNoFriendshipProgress(requester, recipient);
    }

    private org.springframework.test.web.servlet.ResultActions requestFrom(
            Account from,
            Account to
    ) throws Exception {
        return mockMvc.perform(post("/api/friendships/requests")
                        .with(user(from.getEmailNormalized()).roles("PERSON"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(
                                new FriendshipController.FriendshipRequest(
                                        to.getId()))));
    }

    @Test
    void activeBlockPreventsRequestAndAcceptance()
            throws Exception {

        accountBlockRepository.saveAndFlush(
                AccountBlock.block(requester, outsider, now()));
        mockMvc.perform(post("/api/friendships/requests")
                        .with(user(requester.getEmailNormalized()).roles("PERSON"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(
                                new FriendshipController.FriendshipRequest(
                                        outsider.getId()))))
                .andExpect(status().isConflict());

        UUID friendshipId = createRequest(requester, recipient);
        accountBlockRepository.saveAndFlush(
                AccountBlock.block(requester, recipient, now()));

        decide(recipient, friendshipId, "ACCEPT")
                .andExpect(status().isConflict());
        assertThat(friendshipRepository.findById(friendshipId)
                .orElseThrow().getState()).isEqualTo(FriendshipState.PENDING);
        assertThat(eventProbe.count()).isZero();

        UUID reverseRequestId = createRequest(outsider, recipient);
        accountBlockRepository.saveAndFlush(
                AccountBlock.block(recipient, outsider, now()));
        decide(recipient, reverseRequestId, "ACCEPT")
                .andExpect(status().isConflict());
        assertThat(friendshipRepository.findById(reverseRequestId)
                .orElseThrow().getState()).isEqualTo(FriendshipState.PENDING);
        assertThat(eventProbe.count()).isZero();
    }

    @Test
    void friendshipEndpointsRequireAuthenticationAndCsrf()
            throws Exception {

        FriendshipController.FriendshipRequest request =
                new FriendshipController.FriendshipRequest(recipient.getId());
        byte[] body = objectMapper.writeValueAsBytes(request);

        mockMvc.perform(post("/api/friendships/requests")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/friendships/requests")
                        .with(user(requester.getEmailNormalized()).roles("PERSON"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/friendships/requests"))
                .andExpect(status().isUnauthorized());

        UUID friendshipId = createRequest(requester, recipient);
        mockMvc.perform(post("/api/friendships/" + friendshipId + "/decision")
                        .with(user(recipient.getEmailNormalized()).roles("PERSON"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"ACCEPT\"}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(delete("/api/friendships/" + friendshipId)
                        .with(user(requester.getEmailNormalized()).roles("PERSON")))
                .andExpect(status().isForbidden());
        assertThat(friendshipRepository.findById(friendshipId)
                .orElseThrow().getState()).isEqualTo(FriendshipState.PENDING);
        assertThat(eventProbe.count()).isZero();
    }

    @Test
    void participantCanEndAnActiveFriendshipWithoutChangingProgress()
            throws Exception {

        UUID friendshipId = createRequest(requester, recipient);
        decide(recipient, friendshipId, "ACCEPT")
                .andExpect(status().isOk());

        mockMvc.perform(delete("/api/friendships/" + friendshipId)
                        .with(user(requester.getEmailNormalized()).roles("PERSON"))
                        .with(csrf()))
                .andExpect(status().isNoContent());

        assertThat(friendshipRepository.findById(friendshipId)
                .orElseThrow().getState()).isEqualTo(FriendshipState.ENDED);
        assertProgressForBothExactlyOnce();
    }

    private UUID createRequest(Account from, Account to) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/friendships/requests")
                        .with(user(from.getEmailNormalized()).roles("PERSON"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(
                                new FriendshipController.FriendshipRequest(
                                        to.getId()))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.state").value("PENDING"))
                .andReturn();

        JsonNode body = objectMapper.readTree(
                result.getResponse().getContentAsByteArray());
        return UUID.fromString(body.get("id").asText());
    }

    private org.springframework.test.web.servlet.ResultActions decide(
            Account actor,
            UUID friendshipId,
            String decision
    ) throws Exception {
        return mockMvc.perform(post(
                        "/api/friendships/" + friendshipId + "/decision")
                .with(user(actor.getEmailNormalized()).roles("PERSON"))
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"decision\":\"" + decision + "\"}"));
    }

    private void assertProgressForBothExactlyOnce() {
        assertThat(progressRepository.countByPerson_IdAndEventType(
                requester.getId(),
                GoalProgressEventType.FRIENDSHIP_ACCEPTED)).isEqualTo(1);
        assertThat(progressRepository.countByPerson_IdAndEventType(
                recipient.getId(),
                GoalProgressEventType.FRIENDSHIP_ACCEPTED)).isEqualTo(1);
    }

    private void assertNoFriendshipProgress(Account first, Account second) {
        assertThat(progressRepository.countByPerson_IdAndEventType(
                first.getId(),
                GoalProgressEventType.FRIENDSHIP_ACCEPTED)).isZero();
        assertThat(progressRepository.countByPerson_IdAndEventType(
                second.getId(),
                GoalProgressEventType.FRIENDSHIP_ACCEPTED)).isZero();
    }

    private java.util.Optional<cl.entrenos.trust.domain.Friendship> findFriendship(
            Account first,
            Account second
    ) {
        UUID lowerId = first.getId().compareTo(second.getId()) < 0
                ? first.getId()
                : second.getId();
        UUID higherId = lowerId.equals(first.getId())
                ? second.getId()
                : first.getId();
        return friendshipRepository.findByPersonOne_IdAndPersonTwo_Id(
                lowerId, higherId);
    }

    private Account createEligiblePerson(String name) {
        Account account = Account.pendingPerson(
                randomEmail(), passwordEncoder.encode(PASSWORD), now());
        account.attachPersonProfile(new PersonProfile(
                name,
                1980,
                "Conocer personas",
                "Temuco",
                Set.of("Lectura"),
                TextSize.STANDARD,
                null));
        account.applyAdminDecision(ReviewDecision.APPROVE, now());
        account.markEmailVerified(now());
        return accountRepository.saveAndFlush(account);
    }

    private Account createPendingPerson() {
        return accountRepository.saveAndFlush(Account.pendingPerson(
                randomEmail(), passwordEncoder.encode(PASSWORD), now()));
    }

    private Account newAccountReference() {
        Account account = Account.pendingPerson(
                randomEmail(), passwordEncoder.encode(PASSWORD), now());
        account.attachPersonProfile(new PersonProfile(
                "Persona no persistida",
                1980,
                null,
                "Temuco",
                Set.of("Lectura"),
                TextSize.STANDARD,
                null));
        account.applyAdminDecision(ReviewDecision.APPROVE, now());
        account.markEmailVerified(now());
        return account;
    }

    private Account createActiveOrganization() {
        Account account = Account.pendingOrganization(
                randomEmail(), passwordEncoder.encode(PASSWORD), now());
        account.applyOrganizationDecision(ReviewDecision.APPROVE);
        return accountRepository.saveAndFlush(account);
    }

    private OffsetDateTime now() {
        return OffsetDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
    }

    private String randomEmail() {
        return UUID.randomUUID() + "@ejemplo.cl";
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class FriendshipTestConfiguration {

        @Bean
        @Primary
        Clock friendshipTestClock() {
            return Clock.fixed(BASE, ZoneOffset.UTC);
        }

        @Bean
        FriendshipEventProbe friendshipEventProbe() {
            return new FriendshipEventProbe();
        }
    }

    static final class FriendshipEventProbe {

        private final AtomicInteger eventCount = new AtomicInteger();
        private final AtomicBoolean lastEventInTransaction =
                new AtomicBoolean();

        @EventListener
        void record(FriendshipAcceptedEvent ignored) {
            lastEventInTransaction.set(
                    TransactionSynchronizationManager
                            .isActualTransactionActive());
            eventCount.incrementAndGet();
        }

        void reset() {
            eventCount.set(0);
            lastEventInTransaction.set(false);
        }

        int count() {
            return eventCount.get();
        }

        boolean wasLastEventInTransaction() {
            return lastEventInTransaction.get();
        }
    }
}
