package com.grup22.eventreg;

import com.grup22.eventreg.domain.Actor;
import com.grup22.eventreg.domain.EventRepository;
import com.grup22.eventreg.domain.Registration;
import com.grup22.eventreg.domain.RegistrationRepository;
import com.grup22.eventreg.domain.RegistrationStatus;
import com.grup22.eventreg.service.EventService;
import com.grup22.eventreg.service.RegistrationService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * EVR-34 AC5 / SR-8: the cancellation and the promotion are one transaction. Given a full event with
 * a non-empty waiting list, when the promotion fails during a cancellation, the cancellation is
 * rolled back too: the entry stays Registered and the waiting list does not change. Integration test
 * of an existing rule, not a TDD cycle.
 *
 * The promotion is made to fail in the database: a trigger, created for this event only, rejects the
 * update of an entry from WAITLISTED to REGISTERED. The cancellation's own update passes it, so only
 * the promotion fails, when the transaction is flushed at commit. StateChangeRollbackIT covers a
 * different case: a successful cancellation whose transaction is rolled back from outside.
 *
 * Fault this test guards against: if the cancellation were committed before the promotion (for
 * example without the shared transaction of RegistrationService), the entry would stay Cancelled
 * although nobody was promoted, and the test would fail.
 *
 * No class-level @Transactional: the cancellation has to commit (or fail at commit) in its own
 * transaction. The trigger and the class's rows are removed afterwards.
 */
@SpringBootTest
@Import({TestcontainersConfiguration.class, TestClockConfiguration.class})
class CancellationPromotionRollbackIT {

    private static final Instant NOW = Instant.parse("2026-12-10T09:00:00Z");
    private static final String FAILURE = "EVR-34 test: promotion rejected";

    @Autowired EventService eventService;
    @Autowired RegistrationService registrationService;
    @Autowired EventRepository events;
    @Autowired RegistrationRepository registrations;
    @Autowired TestClock clock;
    @Autowired JdbcTemplate jdbc;

    private UUID eventId;

    @BeforeEach
    void createFullEventWithAWaitingList() {
        clock.setTo(NOW);
        eventId = eventService.createEvent("Rollback of promotion", 1, 0, Instant.parse("2026-12-20T18:00:00Z"),
                Instant.parse("2026-12-21T18:00:00Z"), Instant.parse("2026-12-21T21:00:00Z"), "ORG-01").getId();
    }

    @AfterEach
    void removeTriggerAndOwnData() {
        clock.setTo(NOW);
        jdbc.execute("DROP TRIGGER IF EXISTS evr34_reject_promotion ON registration");
        jdbc.execute("DROP FUNCTION IF EXISTS evr34_reject_promotion()");
        jdbc.update("DELETE FROM state_change WHERE registration_id IN (SELECT id FROM registration WHERE event_id = ?)", eventId);
        jdbc.update("DELETE FROM registration WHERE event_id = ?", eventId);
        events.deleteById(eventId);
    }

    @Test
    void failedPromotionRollsBackTheCancellation() {
        Registration registered = registrationService.register(eventId, "S-0001");
        Registration waiting = registrationService.register(eventId, "S-0002");
        Registration secondWaiting = registrationService.register(eventId, "S-0003");
        int positionBefore = registrationService.waitingListPosition(secondWaiting.getId());
        long recordsBefore = recordsOfTheEvent();
        rejectPromotionsOfThisEvent();

        assertThatThrownBy(() -> registrationService.cancel(registered.getId(), new Actor("S-0001", Actor.Role.STUDENT)))
                .rootCause().hasMessageContaining(FAILURE);

        assertThat(statusOf(registered)).isEqualTo(RegistrationStatus.REGISTERED);
        assertThat(statusOf(waiting)).isEqualTo(RegistrationStatus.WAITLISTED);
        assertThat(statusOf(secondWaiting)).isEqualTo(RegistrationStatus.WAITLISTED);
        assertThat(registrationService.waitingListPosition(waiting.getId())).isEqualTo(1);
        assertThat(registrationService.waitingListPosition(secondWaiting.getId())).isEqualTo(positionBefore);
        assertThat(registrations.countByEventIdAndStatus(eventId, RegistrationStatus.REGISTERED)).isEqualTo(1);
        // Neither the cancellation record nor the promotion record (SR-13) remains.
        assertThat(recordsOfTheEvent()).isEqualTo(recordsBefore);
    }

    // --- helpers -----------------------------------------------------------------------------------

    private void rejectPromotionsOfThisEvent() {
        jdbc.execute("CREATE OR REPLACE FUNCTION evr34_reject_promotion() RETURNS trigger AS $$ "
                + "BEGIN RAISE EXCEPTION '" + FAILURE + "'; END; $$ LANGUAGE plpgsql");
        jdbc.execute("CREATE TRIGGER evr34_reject_promotion BEFORE UPDATE ON registration FOR EACH ROW "
                + "WHEN (OLD.event_id = '" + eventId + "'::uuid "
                + "AND OLD.status = 'WAITLISTED' AND NEW.status = 'REGISTERED') "
                + "EXECUTE FUNCTION evr34_reject_promotion()");
    }

    private long recordsOfTheEvent() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM state_change WHERE registration_id IN "
                + "(SELECT id FROM registration WHERE event_id = ?)", Long.class, eventId);
    }

    private RegistrationStatus statusOf(Registration entry) {
        return registrations.findById(entry.getId()).orElseThrow().getStatus();
    }
}
