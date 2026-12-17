package com.grup22.eventreg;

import com.grup22.eventreg.domain.Event;
import com.grup22.eventreg.domain.Registration;
import com.grup22.eventreg.domain.RegistrationStatus;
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
import static org.assertj.core.api.Assertions.catchThrowable;

/**
 * EVR-13 / SR-4: Registered entries never exceed capacity (sequential part only; the concurrent
 * part is decided in ADR-002 on a separate card).
 * Acceptance criterion (US-3 AC1): given an event with free places, when a valid request arrives,
 * then a Registered entry is created only if a place is free.
 *
 * The request that finds the event full is only checked for "not REGISTERED" and "REGISTERED count
 * unchanged": SR-6 later turns it into a WAITLISTED entry and this test must stay valid then.
 */
@SpringBootTest
@Import({TestcontainersConfiguration.class, TestClockConfiguration.class})
@Transactional
class RegistrationCapacityIT {

    @Autowired EventService eventService;
    @Autowired RegistrationService registrationService;

    private UUID eventId;

    @BeforeEach
    void createEventWithCapacityTwo() {
        Event event = eventService.createEvent("Chess tournament", 2, 0,
                Instant.parse("2026-12-20T18:00:00Z"), Instant.parse("2026-12-21T18:00:00Z"),
                Instant.parse("2026-12-21T21:00:00Z"), "ORG-01");
        eventId = event.getId();
    }

    @Test
    void firstRequestIsRegisteredWhilePlacesAreFree() {
        Registration first = registrationService.register(eventId, "S-0001");

        assertThat(first.getStatus()).isEqualTo(RegistrationStatus.REGISTERED);
        assertThat(registeredCount()).isEqualTo(1);
    }

    @Test
    void requestForTheLastFreePlaceIsRegistered() {
        registrationService.register(eventId, "S-0001");

        Registration second = registrationService.register(eventId, "S-0002");

        assertThat(second.getStatus()).isEqualTo(RegistrationStatus.REGISTERED);
        assertThat(registeredCount()).isEqualTo(2);
    }

    @Test
    void requestWhenTheEventIsFullIsNotRegistered() {
        registrationService.register(eventId, "S-0001");
        registrationService.register(eventId, "S-0002");

        // Rejected now (EVENT_FULL); WAITLISTED once SR-6 exists. Either way it must not be REGISTERED.
        catchThrowable(() -> registrationService.register(eventId, "S-0003"));

        assertThat(registeredCount()).isEqualTo(2);
        assertThat(registrationService.listForEvent(eventId))
                .filteredOn(r -> r.getStudentId().equals("S-0003"))
                .noneMatch(r -> r.getStatus() == RegistrationStatus.REGISTERED);
    }

    private long registeredCount() {
        return registrationService.listForEvent(eventId).stream()
                .filter(r -> r.getStatus() == RegistrationStatus.REGISTERED)
                .count();
    }
}
