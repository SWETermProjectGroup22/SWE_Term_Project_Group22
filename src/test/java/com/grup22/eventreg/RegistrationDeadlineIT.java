package com.grup22.eventreg;

import com.grup22.eventreg.domain.Event;
import com.grup22.eventreg.domain.Registration;
import com.grup22.eventreg.domain.RegistrationStatus;
import com.grup22.eventreg.error.DomainException;
import com.grup22.eventreg.service.EventService;
import com.grup22.eventreg.service.RegistrationService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * EVR-14 / SR-5: Reject registration requests received after the registration deadline.
 * Acceptance criterion (US-6 AC2): given a request received after the deadline, when it arrives,
 * then it is rejected and no registration or waiting-list entry is created. A request at exactly
 * the deadline instant is accepted until the client answers (working assumption, Ambiguity Log A8).
 */
@SpringBootTest
@Import({TestcontainersConfiguration.class, TestClockConfiguration.class})
@Transactional
class RegistrationDeadlineIT {

    private static final Instant NOW = Instant.parse("2026-12-10T09:00:00Z");
    private static final Instant DEADLINE = Instant.parse("2026-12-20T18:00:00Z");

    @Autowired EventService eventService;
    @Autowired RegistrationService registrationService;
    @Autowired TestClock clock;

    private UUID eventId;

    @BeforeEach
    void createEventBeforeTheDeadline() {
        clock.setTo(NOW);
        Event event = eventService.createEvent("Acoustic night", 50, 0, DEADLINE,
                Instant.parse("2026-12-21T18:00:00Z"), Instant.parse("2026-12-21T21:00:00Z"), "ORG-01");
        eventId = event.getId();
    }

    /** The TestClock bean is shared by all test classes: put it back so later tests are not affected. */
    @AfterEach
    void resetClock() {
        clock.setTo(NOW);
    }

    @Test
    void rejectsARequestReceivedOneSecondAfterTheDeadline() {
        clock.setTo(DEADLINE.plusSeconds(1));

        assertThatThrownBy(() -> registrationService.register(eventId, "S-0001"))
                .isInstanceOf(DomainException.class)
                .extracting("code").isEqualTo("REGISTRATION_CLOSED");

        assertThat(registrationService.listForEvent(eventId)).isEmpty();
    }

    @Test
    void acceptsARequestReceivedAtTheDeadlineInstant() {
        clock.setTo(DEADLINE);

        Registration registration = registrationService.register(eventId, "S-0001");

        assertThat(registration.getStatus()).isEqualTo(RegistrationStatus.REGISTERED);
        assertThat(registrationService.listForEvent(eventId)).hasSize(1);
    }

    @Test
    void acceptsARequestReceivedOneSecondBeforeTheDeadline() {
        clock.setTo(DEADLINE.minusSeconds(1));

        Registration registration = registrationService.register(eventId, "S-0001");

        assertThat(registration.getStatus()).isEqualTo(RegistrationStatus.REGISTERED);
        assertThat(registrationService.listForEvent(eventId)).hasSize(1);
    }
}
