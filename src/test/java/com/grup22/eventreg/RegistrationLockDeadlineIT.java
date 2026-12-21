package com.grup22.eventreg;

import com.grup22.eventreg.domain.Event;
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
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * EVR-26 AC3 (ADR-002 Decision point 4, SR-5 / A8): a registration request received before the
 * deadline, which has to wait for the event lock, is not rejected as REGISTRATION_CLOSED when the
 * deadline passes while it waits.
 *
 * The test holds the event lock in its own transaction, sends one request that must wait for it,
 * confirms in PostgreSQL that the request really waits on a lock, moves the clock past the deadline
 * and then releases the lock.
 *
 * This is an acceptance test for behaviour that is already on main (PR #24, merged 16 Dec, reads the clock
 * before taking the lock); it is not a TDD cycle, because it could not be Red on this code.
 *
 * No class-level @Transactional: the lock holder and the request must be separate committed
 * transactions, otherwise they would not compete. The test therefore removes its own data.
 */
@SpringBootTest
@Import({TestcontainersConfiguration.class, TestClockConfiguration.class})
class RegistrationLockDeadlineIT {

    private static final Instant DEADLINE = Instant.parse("2026-12-20T18:00:00Z");
    private static final Instant RECEIVED = DEADLINE.minus(Duration.ofMinutes(1));

    @Autowired EventService eventService;
    @Autowired RegistrationService registrationService;
    @Autowired EventRepository events;
    @Autowired RegistrationRepository registrations;
    @Autowired TestClock clock;
    @Autowired PlatformTransactionManager transactionManager;
    @Autowired JdbcTemplate jdbc;

    private UUID eventId;

    @BeforeEach
    void createEventWithFreePlaces() {
        // The clock bean is shared with other test classes; start from a known instant before the deadline.
        clock.setTo(Instant.parse("2026-12-10T09:00:00Z"));
        Event event = eventService.createEvent("Lock and deadline workshop", 10, 0,
                DEADLINE, Instant.parse("2026-12-21T18:00:00Z"),
                Instant.parse("2026-12-21T21:00:00Z"), "ORG-01");
        eventId = event.getId();
    }

    @AfterEach
    void removeOwnData() {
        // SR-13 (EVR-38): the state-change records reference the entries, so they are removed first.
        jdbc.update("DELETE FROM state_change WHERE registration_id IN (SELECT id FROM registration WHERE event_id = ?)", eventId);
        registrations.deleteAll(registrations.findByEventIdOrderByRequestedAtAsc(eventId));
        events.deleteById(eventId);
        // The test moves the shared clock past the deadline; put it back so other test classes start from the default.
        clock.setTo(Instant.parse("2026-12-10T09:00:00Z"));
    }

    /** AC3: received before the deadline, waited for the lock past the deadline, still registered. */
    @Test
    void requestReceivedBeforeTheDeadlineIsNotClosedWhileItWaitsForTheLock() throws Exception {
        ExecutorService requester = Executors.newSingleThreadExecutor();
        try {
            Future<Registration> answer = new TransactionTemplate(transactionManager).execute(lockHolder -> {
                events.findByIdForUpdate(eventId).orElseThrow(); // hold the event lock until this block ends

                clock.setTo(RECEIVED);
                Future<Registration> pending = requester.submit(
                        () -> registrationService.register(eventId, "S-0001"));

                waitUntilARequestWaitsForALock();
                clock.setTo(DEADLINE.plus(Duration.ofMinutes(5))); // the deadline passes while it waits
                assertThat(pending).as("the request must still be waiting for the lock").isNotDone();
                return pending;
            }); // commit: the lock is released here

            Registration entry = answer.get(30, TimeUnit.SECONDS); // no REGISTRATION_CLOSED exception

            assertThat(entry.getStatus()).isEqualTo(RegistrationStatus.REGISTERED);
            assertThat(entry.getRequestedAt()).as("request time is when it was received").isEqualTo(RECEIVED);
            assertThat(registrations.findByEventIdOrderByRequestedAtAsc(eventId))
                    .singleElement()
                    .satisfies(stored -> {
                        assertThat(stored.getStudentId()).isEqualTo("S-0001");
                        assertThat(stored.getStatus()).isEqualTo(RegistrationStatus.REGISTERED);
                    });
        } finally {
            requester.shutdownNow();
        }
    }

    /**
     * Polls PostgreSQL until another session waits on a lock, so the clock is moved only after the
     * request has read it and is blocked; without this the test could pass without any waiting.
     */
    private void waitUntilARequestWaitsForALock() {
        long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (System.nanoTime() < until) {
            Integer waiting = jdbc.queryForObject(
                    "SELECT count(*) FROM pg_stat_activity "
                            + "WHERE datname = current_database() AND wait_event_type = 'Lock'",
                    Integer.class);
            if (waiting != null && waiting > 0) {
                return;
            }
            try {
                Thread.sleep(20);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new AssertionError("interrupted while waiting for the request to block", e);
            }
        }
        throw new AssertionError("no request was waiting for the event lock within 10 s");
    }
}
