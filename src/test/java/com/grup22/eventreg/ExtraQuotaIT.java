package com.grup22.eventreg;

import com.grup22.eventreg.domain.Event;
import com.grup22.eventreg.domain.EventRepository;
import com.grup22.eventreg.domain.PlaceType;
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

/**
 * EVR-27 / CR-1 (1/4): extra quota on events (SR-1, SR-4 as changed by CR-1; ADR-005).
 * Source: Requirement Change Log CR-1; client meeting #2 (13 Dec, G3-G6);
 * Decision Table - Place assignment (CR-1), rules R1, R4, R5.
 *
 * AC1: an event with extra quota -1 is rejected with EXTRA_CAPACITY_INVALID and not stored;
 *      extra quota 0 and 3 are accepted.
 * AC2 (R1): with a free main place, a request is Registered in a main place.
 * AC3 (R4/R5): with all main places taken and extra places not opened, a request from an unmarked
 *      student does not take an extra place; the extra count stays 0.
 * AC4 (API) is in ExtraQuotaApiIT.
 */
@SpringBootTest
@Import({TestcontainersConfiguration.class, TestClockConfiguration.class})
@Transactional
class ExtraQuotaIT {

    private static final Instant DEADLINE = Instant.parse("2026-12-20T18:00:00Z");
    private static final Instant START = Instant.parse("2026-12-21T18:00:00Z");
    private static final Instant END = Instant.parse("2026-12-21T21:00:00Z");

    @Autowired EventService eventService;
    @Autowired RegistrationService registrationService;
    @Autowired EventRepository eventRepository;

    // --- AC1: the extra quota is a non-negative integer ----------------------------------------

    @Test
    void rejectsAnEventWithNegativeExtraQuota() {
        long eventsBefore = eventRepository.count();

        assertThatThrownBy(() -> createEvent(2, -1))
                .isInstanceOf(DomainException.class)
                .extracting("code").isEqualTo("EXTRA_CAPACITY_INVALID");

        assertThat(eventRepository.count()).isEqualTo(eventsBefore);
    }

    @Test
    void acceptsAnEventWithExtraQuotaZero() {
        long eventsBefore = eventRepository.count();

        Event created = createEvent(2, 0);

        assertThat(eventRepository.count()).isEqualTo(eventsBefore + 1);
        assertThat(eventService.getEvent(created.getId()).getExtraCapacity()).isZero();
    }

    @Test
    void acceptsAnEventWithExtraQuotaThreeAndStoresIt() {
        long eventsBefore = eventRepository.count();

        Event created = createEvent(2, 3);

        assertThat(eventRepository.count()).isEqualTo(eventsBefore + 1);
        Event stored = eventService.getEvent(created.getId());
        assertThat(stored.getExtraCapacity()).isEqualTo(3);
        assertThat(stored.getCapacity()).isEqualTo(2);
    }

    // --- AC2 (R1): a free main place is taken as a main place ----------------------------------

    @Test
    void requestWithAFreeMainPlaceIsRegisteredInAMainPlace() {
        UUID eventId = createEvent(2, 3).getId();

        Registration entry = registrationService.register(eventId, "S-0001");

        assertThat(entry.getStatus()).isEqualTo(RegistrationStatus.REGISTERED);
        assertThat(entry.getPlace()).isEqualTo(PlaceType.MAIN);
        assertThat(registeredIn(eventId, PlaceType.MAIN)).isEqualTo(1);
        assertThat(registeredIn(eventId, PlaceType.EXTRA)).isZero();
    }

    // --- AC3 (R4/R5): extra places are not taken while they are not opened --------------------

    @Test
    void unmarkedRequestForAFullEventDoesNotTakeAnExtraPlaceWhileExtraPlacesAreNotOpened() {
        UUID eventId = createEvent(1, 2).getId();
        registrationService.register(eventId, "S-0001");

        Registration second = registrationService.register(eventId, "S-0002");

        assertThat(second.getStatus()).isEqualTo(RegistrationStatus.WAITLISTED);
        assertThat(second.getPlace()).isNull();
        assertThat(registeredIn(eventId, PlaceType.MAIN)).isEqualTo(1);
        assertThat(registeredIn(eventId, PlaceType.EXTRA)).isZero();
    }

    private Event createEvent(int capacity, int extraCapacity) {
        return eventService.createEvent("Board game evening", capacity, extraCapacity,
                DEADLINE, START, END, "ORG-01");
    }

    private long registeredIn(UUID eventId, PlaceType place) {
        return registrationService.listForEvent(eventId).stream()
                .filter(r -> r.getStatus() == RegistrationStatus.REGISTERED)
                .filter(r -> r.getPlace() == place)
                .count();
    }
}
