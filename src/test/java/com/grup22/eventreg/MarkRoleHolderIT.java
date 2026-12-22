package com.grup22.eventreg;

import com.grup22.eventreg.domain.Actor;
import com.grup22.eventreg.domain.Event;
import com.grup22.eventreg.domain.PlaceType;
import com.grup22.eventreg.domain.Registration;
import com.grup22.eventreg.domain.RegistrationRepository;
import com.grup22.eventreg.domain.RegistrationStatus;
import com.grup22.eventreg.error.DomainException;
import com.grup22.eventreg.service.EventService;
import com.grup22.eventreg.service.RegistrationService;
import jakarta.persistence.EntityManager;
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
 * EVR-28 / SR-16 (CR-1): an Organizer marks an entry as a role-holder.
 * AC1 (cycle 2, decision table R2): a marked Waitlisted entry takes a free extra place at once.
 * AC2: with no free extra place it stays Waitlisted (the order on the list is EVR-29).
 * AC3: a marked Registered entry keeps its place.
 * AC4: a Student marking an entry is rejected with FORBIDDEN and nothing changes.
 * Concurrent markings: MarkRoleHolderConcurrencyIT.
 */
@SpringBootTest
@Import({TestcontainersConfiguration.class, TestClockConfiguration.class})
@Transactional
class MarkRoleHolderIT {

    private static final Actor ORGANIZER = new Actor("ORG-01", Actor.Role.ORGANIZER);

    @Autowired EventService eventService;
    @Autowired RegistrationService registrationService;
    @Autowired RegistrationRepository registrations;
    @Autowired EntityManager entityManager;

    private UUID eventId;
    private Registration registered;
    private Registration waitlisted;

    @BeforeEach
    void createFullEventWithOneWaitlistedEntry() {
        Event event = eventService.createEvent("Board game night", 1, 0,
                Instant.parse("2026-12-20T18:00:00Z"), Instant.parse("2026-12-21T18:00:00Z"),
                Instant.parse("2026-12-21T21:00:00Z"), "ORG-01");
        eventId = event.getId();
        registered = registrationService.register(eventId, "S-0001");
        waitlisted = registrationService.register(eventId, "S-0002");
    }

    @Test
    void anOrganizerCanMarkAnEntryAsRoleHolder() {
        registrationService.markRoleHolder(registered.getId(), new Actor("ORG-01", Actor.Role.ORGANIZER));

        assertThat(stored(registered).isRoleHolder()).isTrue();
    }

    @Test
    void anOrganizerOfAnotherEventCanAlsoMark() {
        // SR-16 says "an Organizer"; the client gave all Organizers the same standing (13 Dec, G17).
        registrationService.markRoleHolder(registered.getId(), new Actor("ORG-02", Actor.Role.ORGANIZER));

        assertThat(stored(registered).isRoleHolder()).isTrue();
    }

    @Test
    void aMarkedRegisteredEntryKeepsItsPlace() {
        registrationService.markRoleHolder(registered.getId(), new Actor("ORG-01", Actor.Role.ORGANIZER));

        assertThat(stored(registered).isRoleHolder()).isTrue();
        assertThat(stored(registered).getStatus()).isEqualTo(RegistrationStatus.REGISTERED);
        assertThat(registrations.countByEventIdAndStatus(eventId, RegistrationStatus.REGISTERED)).isEqualTo(1);
        assertThat(stored(waitlisted).getStatus()).isEqualTo(RegistrationStatus.WAITLISTED);
    }

    @Test
    void aStudentCannotMarkAnEntry() {
        assertThatThrownBy(() ->
                registrationService.markRoleHolder(waitlisted.getId(), new Actor("S-0002", Actor.Role.STUDENT)))
                .isInstanceOf(DomainException.class)
                .extracting("code").isEqualTo("FORBIDDEN");

        assertThat(stored(waitlisted).isRoleHolder()).isFalse();
        assertThat(stored(waitlisted).getStatus()).isEqualTo(RegistrationStatus.WAITLISTED);
    }

    @Test
    void aStudentGetsForbiddenEvenForAnUnknownEntry() {
        // The role check comes before the lookup, so a Student cannot learn which entry ids exist.
        assertThatThrownBy(() ->
                registrationService.markRoleHolder(UUID.randomUUID(), new Actor("S-0002", Actor.Role.STUDENT)))
                .isInstanceOf(DomainException.class)
                .extracting("code").isEqualTo("FORBIDDEN");
    }

    @Test
    void markingAnUnknownEntryIsNotFound() {
        assertThatThrownBy(() ->
                registrationService.markRoleHolder(UUID.randomUUID(), new Actor("ORG-01", Actor.Role.ORGANIZER)))
                .isInstanceOf(DomainException.class)
                .extracting("code").isEqualTo("NOT_FOUND");
    }

    // --- Cycle 2: the extra place (AC1, AC2) --------------------------------------------------------

    /** AC1 / R2: main places full, an extra place free. Opening the extra places (SR-17) is not needed. */
    @Test
    void aMarkedWaitlistedEntryTakesAFreeExtraPlace() {
        UUID event = fullEventWithExtraQuota(1);
        Registration waiting = registrationService.register(event, "S-0012");
        Registration behind = registrationService.register(event, "S-0013");

        registrationService.markRoleHolder(waiting.getId(), ORGANIZER);

        assertThat(stored(waiting).isRoleHolder()).isTrue();
        assertThat(stored(waiting).getStatus()).isEqualTo(RegistrationStatus.REGISTERED);
        assertThat(stored(waiting).getPlace()).isEqualTo(PlaceType.EXTRA);
        assertThat(registeredIn(event, PlaceType.MAIN)).isEqualTo(1);
        // It has left the waiting list: the entry behind it is now first.
        assertThat(registrationService.waitingListPosition(behind.getId())).isEqualTo(1);
    }

    /** AC2: the extra quota is a limit; the second role-holder waits. */
    @Test
    void aMarkedWaitlistedEntryStaysWaitlistedWhenTheExtraPlacesAreTaken() {
        UUID event = fullEventWithExtraQuota(1);
        Registration firstMarked = registrationService.register(event, "S-0012");
        Registration secondMarked = registrationService.register(event, "S-0013");

        registrationService.markRoleHolder(firstMarked.getId(), ORGANIZER);
        registrationService.markRoleHolder(secondMarked.getId(), ORGANIZER);

        assertThat(registeredIn(event, PlaceType.EXTRA)).isEqualTo(1);
        assertThat(stored(secondMarked).isRoleHolder()).isTrue();
        assertThat(stored(secondMarked).getStatus()).isEqualTo(RegistrationStatus.WAITLISTED);
        assertThat(stored(secondMarked).getPlace()).isNull();
    }

    /** AC2 with an extra quota of 0 (the event of the setup). */
    @Test
    void aMarkedWaitlistedEntryStaysWaitlistedWithoutExtraQuota() {
        registrationService.markRoleHolder(waitlisted.getId(), ORGANIZER);

        assertThat(stored(waitlisted).isRoleHolder()).isTrue();
        assertThat(stored(waitlisted).getStatus()).isEqualTo(RegistrationStatus.WAITLISTED);
    }

    /** AC3 with a free extra place: the entry does not move from its main place. */
    @Test
    void aMarkedRegisteredEntryKeepsItsMainPlaceWhenAnExtraPlaceIsFree() {
        UUID event = fullEventWithExtraQuota(1);
        Registration inMainPlace = registrations.findByEventIdOrderByRequestedAtAsc(event).get(0);

        registrationService.markRoleHolder(inMainPlace.getId(), ORGANIZER);

        assertThat(stored(inMainPlace).getPlace()).isEqualTo(PlaceType.MAIN);
        assertThat(registeredIn(event, PlaceType.EXTRA)).isZero();
    }

    /** A24: marking a cancelled entry is not prevented, but the entry does not come back (SR-11). */
    @Test
    void aMarkedCancelledEntryTakesNoExtraPlace() {
        UUID event = fullEventWithExtraQuota(1);
        Registration cancelled = registrationService.register(event, "S-0012");
        registrationService.cancel(cancelled.getId(), new Actor("S-0012", Actor.Role.STUDENT));

        registrationService.markRoleHolder(cancelled.getId(), ORGANIZER);

        assertThat(stored(cancelled).getStatus()).isEqualTo(RegistrationStatus.CANCELLED);
        assertThat(registeredIn(event, PlaceType.EXTRA)).isZero();
    }

    /** An event with one main place, taken by S-0011. */
    private UUID fullEventWithExtraQuota(int extraCapacity) {
        UUID id = eventService.createEvent("Open mic evening", 1, extraCapacity,
                Instant.parse("2026-12-20T18:00:00Z"), Instant.parse("2026-12-21T18:00:00Z"),
                Instant.parse("2026-12-21T21:00:00Z"), "ORG-01").getId();
        registrationService.register(id, "S-0011");
        return id;
    }

    private long registeredIn(UUID event, PlaceType place) {
        return registrations.countByEventIdAndStatusAndPlace(event, RegistrationStatus.REGISTERED, place);
    }

    /** Reads the stored row: flush writes pending changes, clear drops the managed copy of the test transaction. */
    private Registration stored(Registration entry) {
        entityManager.flush();
        entityManager.clear();
        return registrations.findById(entry.getId()).orElseThrow();
    }
}
