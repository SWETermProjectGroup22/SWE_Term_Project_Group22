package com.grup22.eventreg;

import com.grup22.eventreg.domain.Actor;
import com.grup22.eventreg.domain.Event;
import com.grup22.eventreg.domain.Registration;
import com.grup22.eventreg.domain.RegistrationStatus;
import com.grup22.eventreg.error.DomainException;
import com.grup22.eventreg.service.EventService;
import com.grup22.eventreg.service.RegistrationService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** EVR-10: the schema, mapping and basic operations work against PostgreSQL. No business rules. */
@SpringBootTest
@Import({TestcontainersConfiguration.class, TestClockConfiguration.class})
@Transactional
class FoundationIT {

    @Autowired EventService eventService;
    @Autowired RegistrationService registrationService;
    @Autowired TestClock clock;

    @Test
    void storesAnEventAndReadsItBack() {
        Event created = eventService.createEvent("Acoustic night", 50, 0,
                Instant.parse("2026-12-20T18:00:00Z"), Instant.parse("2026-12-21T18:00:00Z"),
                Instant.parse("2026-12-21T21:00:00Z"), "ORG-01");

        Event loaded = eventService.getEvent(created.getId());

        assertThat(loaded.getTitle()).isEqualTo("Acoustic night");
        assertThat(loaded.getCapacity()).isEqualTo(50);
        assertThat(loaded.getRegistrationDeadline()).isEqualTo(Instant.parse("2026-12-20T18:00:00Z"));
    }

    @Test
    void registersAndCancelsWithTheTimeFromTheClock() {
        Event event = eventService.createEvent("Workshop", 10, 0,
                Instant.parse("2026-12-20T18:00:00Z"), Instant.parse("2026-12-21T18:00:00Z"),
                Instant.parse("2026-12-21T21:00:00Z"), "ORG-01");

        Registration registration = registrationService.register(event.getId(), "S-0001");
        assertThat(registration.getStatus()).isEqualTo(RegistrationStatus.REGISTERED);
        assertThat(registration.getRequestedAt()).isEqualTo(clock.instant());

        registrationService.cancel(registration.getId(), new Actor("S-0001", Actor.Role.STUDENT));

        assertThat(registrationService.listForEvent(event.getId()))
                .singleElement()
                .extracting(Registration::getStatus)
                .isEqualTo(RegistrationStatus.CANCELLED);
    }

    @Test
    void unknownEventIsNotFound() {
        assertThatThrownBy(() -> registrationService.register(UUID.randomUUID(), "S-0001"))
                .isInstanceOf(DomainException.class)
                .extracting("code").isEqualTo("NOT_FOUND");
    }
}
