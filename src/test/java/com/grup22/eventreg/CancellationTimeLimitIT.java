package com.grup22.eventreg;

import com.grup22.eventreg.domain.Actor;
import com.grup22.eventreg.domain.Event;
import com.grup22.eventreg.domain.Registration;
import com.grup22.eventreg.domain.RegistrationRepository;
import com.grup22.eventreg.domain.RegistrationStatus;
import com.grup22.eventreg.error.DomainException;
import com.grup22.eventreg.service.EventService;
import com.grup22.eventreg.service.RegistrationService;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * EVR-23 / SR-9: a cancellation request received later than 3 hours before the start of the event
 * is rejected with CANCELLATION_CLOSED (HTTP 409); the entry does not change and nobody is promoted.
 * Source: client meeting #2 (13 Dec, G16), Change Log CL-1; US-5 AC4.
 * Boundary (working assumption of the Requirements Lead, 13 Dec): a request at exactly 3 hours
 * before the start is accepted, one second later it is rejected. A20 (assumption: yes): the limit
 * also applies to an organizer. Order of checks (SR-9 owner, 14 Dec): SR-7 before SR-9.
 *
 * The event has capacity 1, so the second student is Waitlisted. Promotion (SR-8, EVR-49) is not on
 * main yet, so the check that the Waitlisted entry does not change guards against a future promotion
 * after a rejected cancellation; today it cannot fail for that reason.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, TestClockConfiguration.class})
@Transactional
class CancellationTimeLimitIT {

    private static final Instant NOW = Instant.parse("2026-12-10T09:00:00Z");
    private static final Instant START = Instant.parse("2026-12-21T18:00:00Z");
    private static final Instant LIMIT = START.minus(Duration.ofHours(3)); // 15:00, still accepted

    private static final Actor OWNER = new Actor("S-0001", Actor.Role.STUDENT);
    private static final Actor ORGANIZER = new Actor("ORG-01", Actor.Role.ORGANIZER);

    @Autowired EventService eventService;
    @Autowired RegistrationService registrationService;
    @Autowired RegistrationRepository registrations;
    @Autowired TestClock clock;
    @Autowired MockMvc mvc;
    @Autowired EntityManager entityManager;

    private Registration registered;
    private Registration waitlisted;

    @BeforeEach
    void createFullEventWithOneRegisteredAndOneWaitlistedEntry() {
        clock.setTo(NOW);
        Event event = eventService.createEvent("Poetry evening", 1, 0,
                Instant.parse("2026-12-20T18:00:00Z"), START, Instant.parse("2026-12-21T21:00:00Z"), "ORG-01");
        registered = registrationService.register(event.getId(), "S-0001");
        waitlisted = registrationService.register(event.getId(), "S-0002");
    }

    /** The TestClock bean is shared by all test classes: put it back so later tests are not affected. */
    @AfterEach
    void resetClock() {
        clock.setTo(NOW);
    }

    // --- AC1, AC2: cancellations up to the limit are accepted ---------------------------------

    @Test
    void cancellationFourHoursBeforeTheStartIsAccepted() {
        clock.setTo(START.minus(Duration.ofHours(4)));

        registrationService.cancel(registered.getId(), OWNER);

        assertThat(statusOf(registered)).isEqualTo(RegistrationStatus.CANCELLED);
    }

    @Test
    void cancellationAtExactlyThreeHoursBeforeTheStartIsAccepted() {
        clock.setTo(LIMIT);

        registrationService.cancel(registered.getId(), OWNER);

        assertThat(statusOf(registered)).isEqualTo(RegistrationStatus.CANCELLED);
    }

    // --- AC3: one second after the limit the request is rejected ---------------------------------

    @Test
    void cancellationOneSecondAfterTheLimitIsRejectedAndNothingChanges() {
        clock.setTo(LIMIT.plusSeconds(1));

        assertThatThrownBy(() -> registrationService.cancel(registered.getId(), OWNER))
                .isInstanceOf(DomainException.class)
                .extracting("code").isEqualTo("CANCELLATION_CLOSED");

        assertThat(statusOf(registered)).isEqualTo(RegistrationStatus.REGISTERED);
        assertThat(statusOf(waitlisted)).isEqualTo(RegistrationStatus.WAITLISTED);
    }

    @Test
    void cancellationAfterTheEventHasStartedIsRejected() {
        clock.setTo(START.plus(Duration.ofHours(1)));

        assertThatThrownBy(() -> registrationService.cancel(registered.getId(), OWNER))
                .isInstanceOf(DomainException.class)
                .extracting("code").isEqualTo("CANCELLATION_CLOSED");

        assertThat(statusOf(registered)).isEqualTo(RegistrationStatus.REGISTERED);
        assertThat(statusOf(waitlisted)).isEqualTo(RegistrationStatus.WAITLISTED);
    }

    // --- AC4: the limit also applies to the organizer of the event (A20) ------------------------

    @Test
    void organizerCancellationAfterTheLimitIsRejected() {
        clock.setTo(LIMIT.plusSeconds(1));

        assertThatThrownBy(() -> registrationService.cancel(registered.getId(), ORGANIZER))
                .isInstanceOf(DomainException.class)
                .extracting("code").isEqualTo("CANCELLATION_CLOSED");

        assertThat(statusOf(registered)).isEqualTo(RegistrationStatus.REGISTERED);
        assertThat(statusOf(waitlisted)).isEqualTo(RegistrationStatus.WAITLISTED);
    }

    // --- A23 (working assumption, Requirements Lead, 15 Dec; client to confirm on 18 Dec) ---------
    // The limit applies only to Registered entries: a Waitlisted entry holds no place, so it can be
    // cancelled at any time. If the client answers differently, this test changes in the CR PR.

    @Test
    void cancellingAWaitlistedEntryAfterTheLimitIsAccepted() {
        clock.setTo(LIMIT.plusSeconds(1));

        assertThatCode(() ->
                registrationService.cancel(waitlisted.getId(), new Actor("S-0002", Actor.Role.STUDENT)))
                .doesNotThrowAnyException();

        assertThat(statusOf(waitlisted)).isEqualTo(RegistrationStatus.CANCELLED);
        assertThat(statusOf(registered)).isEqualTo(RegistrationStatus.REGISTERED);
    }

    // --- AC5: SR-7 is checked before SR-9 -------------------------------------------------------

    @Test
    void callerWhoMayNotCancelGetsForbiddenEvenAfterTheLimit() {
        clock.setTo(LIMIT.plusSeconds(1));

        assertThatThrownBy(() ->
                registrationService.cancel(registered.getId(), new Actor("S-0003", Actor.Role.STUDENT)))
                .isInstanceOf(DomainException.class)
                .extracting("code").isEqualTo("FORBIDDEN");

        assertThat(statusOf(registered)).isEqualTo(RegistrationStatus.REGISTERED);
    }

    // --- Order SR-7 -> SR-11 -> SR-9 (SR-9 owner, 14 Dec): the state is checked before the time ----

    @Test
    void cancellingACancelledEntryAfterTheLimitIsAnInvalidTransition() {
        clock.setTo(LIMIT);
        registrationService.cancel(registered.getId(), OWNER);
        clock.setTo(LIMIT.plusSeconds(1));

        assertThatThrownBy(() -> registrationService.cancel(registered.getId(), OWNER))
                .isInstanceOf(DomainException.class)
                .extracting("code").isEqualTo("INVALID_STATE_TRANSITION");

        assertThat(statusOf(registered)).isEqualTo(RegistrationStatus.CANCELLED);
    }

    // --- API: the error code reaches the caller as 409 (SR-14 error contract) ---------------------

    @Test
    void cancellationAfterTheLimitThroughTheApiIsAConflict() throws Exception {
        clock.setTo(LIMIT.plusSeconds(1));

        mvc.perform(post("/api/registrations/" + registered.getId() + "/cancel")
                        .with(TestLogin.asStudent("S-0001"))
                        .param("actorId", "S-0001").param("role", "STUDENT"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CANCELLATION_CLOSED"))
                .andExpect(jsonPath("$.message").isNotEmpty());

        assertThat(statusOf(registered)).isEqualTo(RegistrationStatus.REGISTERED);
        assertThat(statusOf(waitlisted)).isEqualTo(RegistrationStatus.WAITLISTED);
    }

    // --- helpers --------------------------------------------------------------------------------

    /** Reads the stored row: flush and clear, so findById does not return the managed object. */
    private RegistrationStatus statusOf(Registration entry) {
        entityManager.flush();
        entityManager.clear();
        return registrations.findById(entry.getId()).orElseThrow().getStatus();
    }
}
