package com.grup22.eventreg;

import com.grup22.eventreg.domain.Actor;
import com.grup22.eventreg.domain.Event;
import com.grup22.eventreg.domain.Registration;
import com.grup22.eventreg.domain.RegistrationStatus;
import com.grup22.eventreg.error.DomainException;
import com.grup22.eventreg.service.EventService;
import com.grup22.eventreg.service.RegistrationService;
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
 * EVR-12 / SR-3: At most one active registration or waiting-list entry per student per event;
 * a repeated request is rejected without changing records.
 * Acceptance criterion (US-2 AC1): given a student with an active registration or waiting-list
 * entry for an event, when the same student requests again, then the request is rejected and
 * records do not change.
 *
 * Decision (9 Dec, see PR): a student whose entry was CANCELLED may not register again for the
 * same event. The WAITLISTED case is added once SR-6 (EVR-22) is on main.
 */
@SpringBootTest
@Import({TestcontainersConfiguration.class, TestClockConfiguration.class})
@Transactional
class DuplicateRegistrationIT {

    @Autowired EventService eventService;
    @Autowired RegistrationService registrationService;

    private UUID eventId;

    @BeforeEach
    void createEvent() {
        Event event = eventService.createEvent("Photography walk", 10, 0,
                Instant.parse("2026-12-20T18:00:00Z"), Instant.parse("2026-12-21T18:00:00Z"),
                Instant.parse("2026-12-21T21:00:00Z"), "ORG-01");
        eventId = event.getId();
    }

    @Test
    void secondRequestWhileRegisteredIsRejected() {
        Registration existing = registrationService.register(eventId, "S-0001");

        assertThatThrownBy(() -> registrationService.register(eventId, "S-0001"))
                .isInstanceOf(DomainException.class)
                .extracting("code").isEqualTo("DUPLICATE_REGISTRATION");

        assertThat(registrationService.listForEvent(eventId))
                .singleElement()
                .satisfies(r -> {
                    assertThat(r.getId()).isEqualTo(existing.getId());
                    assertThat(r.getStatus()).isEqualTo(RegistrationStatus.REGISTERED);
                });
    }

    @Test
    void requestAfterCancellationIsRejected() {
        Registration existing = registrationService.register(eventId, "S-0001");
        registrationService.cancel(existing.getId(), new Actor("S-0001", Actor.Role.STUDENT));

        assertThatThrownBy(() -> registrationService.register(eventId, "S-0001"))
                .isInstanceOf(DomainException.class)
                .extracting("code").isEqualTo("DUPLICATE_REGISTRATION");

        assertThat(registrationService.listForEvent(eventId))
                .singleElement()
                .satisfies(r -> {
                    assertThat(r.getId()).isEqualTo(existing.getId());
                    assertThat(r.getStatus()).isEqualTo(RegistrationStatus.CANCELLED);
                });
    }

    @Test
    void differentStudentIsAccepted() {
        registrationService.register(eventId, "S-0001");

        Registration other = registrationService.register(eventId, "S-0002");

        assertThat(other.getStatus()).isEqualTo(RegistrationStatus.REGISTERED);
        assertThat(registrationService.listForEvent(eventId)).hasSize(2);
    }
}
