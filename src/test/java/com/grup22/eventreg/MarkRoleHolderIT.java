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
 * EVR-28 cycle 1 / SR-16 (CR-1): an Organizer marks an entry as a role-holder.
 * AC3: a marked Registered entry keeps its place.
 * AC4: a Student marking an entry is rejected with FORBIDDEN and nothing changes.
 * The extra place (AC1) needs the extra quota of EVR-27 and comes in cycle 2.
 */
@SpringBootTest
@Import({TestcontainersConfiguration.class, TestClockConfiguration.class})
@Transactional
class MarkRoleHolderIT {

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

    /** Reads the stored row: flush writes pending changes, clear drops the managed copy of the test transaction. */
    private Registration stored(Registration entry) {
        entityManager.flush();
        entityManager.clear();
        return registrations.findById(entry.getId()).orElseThrow();
    }
}
