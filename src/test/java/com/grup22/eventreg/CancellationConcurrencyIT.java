package com.grup22.eventreg;

import com.grup22.eventreg.domain.Actor;
import com.grup22.eventreg.domain.EventRepository;
import com.grup22.eventreg.domain.Registration;
import com.grup22.eventreg.domain.RegistrationRepository;
import com.grup22.eventreg.domain.RegistrationStatus;
import com.grup22.eventreg.domain.StateChange;
import com.grup22.eventreg.domain.StateChangeRepository;
import com.grup22.eventreg.error.DomainException;
import com.grup22.eventreg.service.EventService;
import com.grup22.eventreg.service.RegistrationService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * EVR-57 (AC4 of EVR-26; SR-4, SR-8, SR-11, ADR-002 decision point 1): two simultaneous cancellations of
 * the same Registered entry free one place, so exactly one Waitlisted entry is promoted.
 *
 * The test holds the event lock in its own transaction until PostgreSQL shows that both cancellations wait
 * for it, and then releases the lock. So the two requests always overlap, also on a slow machine. If
 * cancel loaded the entry before the lock, both requests would see it as Registered.
 *
 * This is an acceptance test for behaviour that is already on main (PR #36, EVR-49); it is not a TDD
 * cycle, because it could not be Red on this code.
 *
 * No class-level @Transactional: the requests must be separate committed transactions, otherwise they
 * would not compete. The test therefore removes its own data.
 */
@SpringBootTest
@Import({TestcontainersConfiguration.class, TestClockConfiguration.class})
class CancellationConcurrencyIT {

    private static final Instant NOW = Instant.parse("2026-12-10T09:00:00Z");
    private static final int CAPACITY = 2;

    @Autowired EventService eventService;
    @Autowired RegistrationService registrationService;
    @Autowired EventRepository events;
    @Autowired RegistrationRepository registrations;
    @Autowired StateChangeRepository stateChanges;
    @Autowired TestClock clock;
    @Autowired PlatformTransactionManager transactionManager;
    @Autowired JdbcTemplate jdbc;

    private UUID eventId;
    private UUID cancelled;
    private UUID otherRegistered;
    private UUID firstWaiting;
    private UUID secondWaiting;

    /** A full event with two places and two waiting entries. */
    @BeforeEach
    void createFullEventWithTwoWaitingEntries() {
        // The clock bean is shared with other test classes; start from a known instant before the deadline.
        clock.setTo(NOW);
        eventId = eventService.createEvent("Double cancellation workshop", CAPACITY, 0,
                Instant.parse("2026-12-20T18:00:00Z"), Instant.parse("2026-12-21T18:00:00Z"),
                Instant.parse("2026-12-21T21:00:00Z"), "ORG-01").getId();
        cancelled = registrationService.register(eventId, "S-0001").getId();
        otherRegistered = registrationService.register(eventId, "S-0002").getId();
        firstWaiting = registrationService.register(eventId, "S-0101").getId();
        secondWaiting = registrationService.register(eventId, "S-0102").getId();
    }

    @AfterEach
    void removeOwnData() {
        // SR-13 (EVR-38): the state-change records reference the entries, so they are removed first.
        jdbc.update("DELETE FROM state_change WHERE registration_id IN (SELECT id FROM registration WHERE event_id = ?)", eventId);
        registrations.deleteAll(registrations.findByEventIdOrderByRequestedAtAsc(eventId));
        events.deleteById(eventId);
    }

    /** The student and the Organizer cancel the same entry at the same time. */
    @Test
    void twoSimultaneousCancellationsOfTheSameEntryPromoteExactlyOneWaitingEntry() throws Exception {
        List<String> outcomes = cancelAtTheSameTime(
                new Actor("S-0001", Actor.Role.STUDENT), new Actor("ORG-01", Actor.Role.ORGANIZER));

        // One request cancels the entry; the other one sees it as Cancelled and is rejected (SR-11).
        assertThat(outcomes).containsExactlyInAnyOrder("CANCELLED", "INVALID_STATE_TRANSITION");

        assertThat(statusOf(cancelled)).isEqualTo(RegistrationStatus.CANCELLED);
        assertThat(statusOf(otherRegistered)).isEqualTo(RegistrationStatus.REGISTERED);
        assertThat(statusOf(firstWaiting)).as("earliest waiting entry").isEqualTo(RegistrationStatus.REGISTERED);
        assertThat(statusOf(secondWaiting)).as("second waiting entry").isEqualTo(RegistrationStatus.WAITLISTED);
        assertThat(registrations.countByEventIdAndStatus(eventId, RegistrationStatus.REGISTERED))
                .as("REGISTERED entries for an event with %d places", CAPACITY)
                .isEqualTo(CAPACITY);

        // SR-13: the rejected request leaves no record: one cancellation and one promotion are recorded.
        assertThat(changesOf(cancelled)).singleElement()
                .satisfies(change -> assertThat(change.getNewStatus()).isEqualTo(RegistrationStatus.CANCELLED));
        assertThat(changesOf(firstWaiting)).singleElement()
                .satisfies(change -> assertThat(change.getNewStatus()).isEqualTo(RegistrationStatus.REGISTERED));
        assertThat(changesOf(secondWaiting)).isEmpty();
    }

    // --- helpers -----------------------------------------------------------------------------------

    /** Returns the outcome of each request: the new status of the entry or the error code. */
    private List<String> cancelAtTheSameTime(Actor first, Actor second) throws Exception {
        ExecutorService requesters = Executors.newFixedThreadPool(2);
        try {
            List<Future<String>> answers = new TransactionTemplate(transactionManager).execute(lockHolder -> {
                events.findByIdForUpdate(eventId).orElseThrow(); // hold the event lock until this block ends
                List<Future<String>> pending = List.of(
                        requesters.submit(() -> cancel(first)),
                        requesters.submit(() -> cancel(second)));
                waitUntilRequestsWaitForALock(2);
                return pending;
            }); // commit: the lock is released here

            return List.of(answers.get(0).get(30, TimeUnit.SECONDS), answers.get(1).get(30, TimeUnit.SECONDS));
        } finally {
            requesters.shutdownNow();
        }
    }

    /** Any other exception (e.g. a deadlock) is not caught, so it fails the test. */
    private String cancel(Actor actor) {
        try {
            return registrationService.cancel(cancelled, actor).getStatus().name();
        } catch (DomainException rejected) {
            return rejected.getCode();
        }
    }

    /**
     * Polls PostgreSQL until the given number of sessions wait on a lock; without this the test could pass
     * although the requests ran one after the other. Every poll uses its own transaction, because
     * PostgreSQL keeps one view of pg_stat_activity for a whole transaction.
     */
    private void waitUntilRequestsWaitForALock(int expected) {
        TransactionTemplate ownTransaction = new TransactionTemplate(transactionManager);
        ownTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (System.nanoTime() < until) {
            Integer waiting = ownTransaction.execute(poll -> jdbc.queryForObject(
                    "SELECT count(*) FROM pg_stat_activity "
                            + "WHERE datname = current_database() AND wait_event_type = 'Lock'",
                    Integer.class));
            if (waiting != null && waiting >= expected) {
                return;
            }
            try {
                Thread.sleep(20);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new AssertionError("interrupted while waiting for the requests to block", e);
            }
        }
        throw new AssertionError(expected + " requests were not waiting for the event lock within 10 s");
    }

    private RegistrationStatus statusOf(UUID registrationId) {
        return registrations.findById(registrationId).map(Registration::getStatus).orElseThrow();
    }

    /** The state changes after the registration itself (which has no previous state). */
    private List<StateChange> changesOf(UUID registrationId) {
        return stateChanges.findByRegistrationId(registrationId).stream()
                .filter(change -> change.getPreviousStatus() != null)
                .toList();
    }
}
