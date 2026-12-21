package com.grup22.eventreg;

import com.grup22.eventreg.domain.Actor;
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
import static org.assertj.core.api.Assertions.assertThatCode;

/**
 * EVR-48, second cycle / SR-9 (decision of the Requirements Lead on EVR-43, 20 Dec): a cancellation
 * is "received" before it waits for the event lock, as a registration is (ADR-002 Decision point 4).
 * A cancellation received before its limit, which has to wait for the event lock, is not rejected as
 * CANCELLATION_CLOSED when the limit passes while it waits.
 *
 * The test holds the event lock in its own transaction, sends one cancellation that must wait for it,
 * confirms in PostgreSQL that the request really waits on a lock, moves the clock past the 3-hour
 * limit of a Student's Registered entry and then releases the lock (same method as
 * RegistrationLockDeadlineIT for SR-5).
 *
 * No class-level @Transactional: the lock holder and the request must be separate committed
 * transactions, otherwise they would not compete. The test therefore removes its own data.
 */
@SpringBootTest
@Import({TestcontainersConfiguration.class, TestClockConfiguration.class})
class CancellationLockTimeLimitIT {

    private static final Instant DEFAULT_NOW = Instant.parse("2026-12-10T09:00:00Z");
    private static final Instant START = Instant.parse("2026-12-21T18:00:00Z");
    private static final Instant LIMIT = START.minus(Duration.ofHours(3)); // Student, Registered entry
    private static final Instant RECEIVED = LIMIT.minus(Duration.ofMinutes(1));

    private static final Actor OWNER = new Actor("S-0001", Actor.Role.STUDENT);

    @Autowired EventService eventService;
    @Autowired RegistrationService registrationService;
    @Autowired EventRepository events;
    @Autowired RegistrationRepository registrations;
    @Autowired TestClock clock;
    @Autowired PlatformTransactionManager transactionManager;
    @Autowired JdbcTemplate jdbc;

    private UUID eventId;
    private Registration registered;

    @BeforeEach
    void createEventWithOneRegisteredEntry() {
        // The clock bean is shared with other test classes; start from a known instant before the deadline.
        clock.setTo(DEFAULT_NOW);
        Event event = eventService.createEvent("Lock and cancellation limit workshop", 10, 0,
                Instant.parse("2026-12-20T18:00:00Z"), START, Instant.parse("2026-12-21T21:00:00Z"), "ORG-01");
        eventId = event.getId();
        registered = registrationService.register(eventId, "S-0001");
    }

    @AfterEach
    void removeOwnData() {
        registrations.deleteAll(registrations.findByEventIdOrderByRequestedAtAsc(eventId));
        events.deleteById(eventId);
        // The test moves the shared clock past the limit; put it back so other test classes start from the default.
        clock.setTo(DEFAULT_NOW);
    }

    /** Received one minute before the limit, waited for the lock past the limit, still cancelled. */
    @Test
    void cancellationReceivedBeforeTheLimitIsNotClosedWhileItWaitsForTheLock() throws Exception {
        ExecutorService requester = Executors.newSingleThreadExecutor();
        try {
            Future<Registration> answer = new TransactionTemplate(transactionManager).execute(lockHolder -> {
                events.findByIdForUpdate(eventId).orElseThrow(); // hold the event lock until this block ends

                clock.setTo(RECEIVED);
                Future<Registration> pending = requester.submit(
                        () -> registrationService.cancel(registered.getId(), OWNER));

                waitUntilARequestWaitsForALock();
                clock.setTo(LIMIT.plus(Duration.ofMinutes(5))); // the limit passes while it waits
                assertThat(pending).as("the request must still be waiting for the lock").isNotDone();
                return pending;
            }); // commit: the lock is released here

            assertThatCode(() -> answer.get(30, TimeUnit.SECONDS))
                    .as("no CANCELLATION_CLOSED: the request was received before the limit")
                    .doesNotThrowAnyException();

            assertThat(registrations.findById(registered.getId()))
                    .get()
                    .extracting(Registration::getStatus)
                    .isEqualTo(RegistrationStatus.CANCELLED);
        } finally {
            requester.shutdownNow();
        }
    }

    /**
     * Polls PostgreSQL until another session waits on a lock, so the clock is moved only after the
     * request has (or should have) read it and is blocked; without this the test could pass without any waiting.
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
