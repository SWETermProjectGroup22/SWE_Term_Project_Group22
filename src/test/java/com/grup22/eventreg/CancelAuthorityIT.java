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
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * EVR-21 / SR-7: Only the owning student or an organizer of the event can cancel a registration.
 * Acceptance criterion (US-5 AC3): given a registration, when someone other than its student or
 * an organizer of the event tries to cancel it, then the request is rejected.
 * Boundary (team guide, Appendix C): another student and the organizer of another event are
 * rejected; a rejected request leaves the registration unchanged. Only an actor with the ORGANIZER
 * role counts as the event's organizer (PR #14 review): the organizer's id with the STUDENT role is
 * rejected.
 * Changed by CR-2 (EVR-48): any Organizer can cancel, also the organizer of another event;
 * organizerOfAnotherEventIsRejected was replaced by organizerOfAnotherEventCanCancel.
 */
@SpringBootTest
@Import({TestcontainersConfiguration.class, TestClockConfiguration.class})
@Transactional
class CancelAuthorityIT {

    @Autowired EventService eventService;
    @Autowired RegistrationService registrationService;

    private UUID eventId;
    private Registration registration;

    @BeforeEach
    void createEventWithOneRegistration() {
        Event event = eventService.createEvent("Board game night", 10, 0,
                Instant.parse("2026-12-20T18:00:00Z"), Instant.parse("2026-12-21T18:00:00Z"),
                Instant.parse("2026-12-21T21:00:00Z"), "ORG-01");
        eventId = event.getId();
        registration = registrationService.register(eventId, "S-0001");
    }

    @Test
    void owningStudentCanCancel() {
        registrationService.cancel(registration.getId(), new Actor("S-0001", Actor.Role.STUDENT));

        assertThat(statusOfTheRegistration()).isEqualTo(RegistrationStatus.CANCELLED);
    }

    @Test
    void organizerOfTheEventCanCancel() {
        registrationService.cancel(registration.getId(), new Actor("ORG-01", Actor.Role.ORGANIZER));

        assertThat(statusOfTheRegistration()).isEqualTo(RegistrationStatus.CANCELLED);
    }

    @Test
    void anotherStudentIsRejected() {
        assertThatThrownBy(() ->
                registrationService.cancel(registration.getId(), new Actor("S-0002", Actor.Role.STUDENT)))
                .isInstanceOf(DomainException.class)
                .extracting("code").isEqualTo("FORBIDDEN");

        assertThat(statusOfTheRegistration()).isEqualTo(RegistrationStatus.REGISTERED);
    }

    /** Replaces organizerOfAnotherEventIsRejected (EVR-21): CR-2 lets any Organizer cancel (EVR-48, AC4). */
    @Test
    void organizerOfAnotherEventCanCancel() {
        assertThatCode(() ->
                registrationService.cancel(registration.getId(), new Actor("ORG-02", Actor.Role.ORGANIZER)))
                .doesNotThrowAnyException();

        assertThat(statusOfTheRegistration()).isEqualTo(RegistrationStatus.CANCELLED);
    }

    @Test
    void organizerIdWithStudentRoleIsRejected() {
        assertThatThrownBy(() ->
                registrationService.cancel(registration.getId(), new Actor("ORG-01", Actor.Role.STUDENT)))
                .isInstanceOf(DomainException.class)
                .extracting("code").isEqualTo("FORBIDDEN");

        assertThat(statusOfTheRegistration()).isEqualTo(RegistrationStatus.REGISTERED);
    }

    private RegistrationStatus statusOfTheRegistration() {
        return registrationService.listForEvent(eventId).stream()
                .filter(r -> r.getId().equals(registration.getId()))
                .findFirst().orElseThrow()
                .getStatus();
    }
}
