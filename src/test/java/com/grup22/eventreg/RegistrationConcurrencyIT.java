package com.grup22.eventreg;

import com.grup22.eventreg.domain.Event;
import com.grup22.eventreg.domain.EventRepository;
import com.grup22.eventreg.domain.Registration;
import com.grup22.eventreg.domain.RegistrationRepository;
import com.grup22.eventreg.domain.RegistrationStatus;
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

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * EVR-26 / SR-4 (concurrent part), NFR-1: 100 concurrent registration requests on an event with
 * 10 places result in exactly 10 Registered entries. Implementation per ADR-002 (event lock).
 *
 * No class-level @Transactional: every request must run in its own committed transaction, as in
 * production, otherwise the requests would not compete. The test therefore removes its own data.
 *
 * Only "exactly 10 REGISTERED" and "no unexpected error" are asserted, not the status of the other
 * 90 requests (WAITLISTED today, SR-6), so the test stays valid when CR-1 changes place assignment.
 */
@SpringBootTest
@Import({TestcontainersConfiguration.class, TestClockConfiguration.class})
class RegistrationConcurrencyIT {

    private static final int CAPACITY = 10;
    private static final int REQUESTS = 100;

    @Autowired EventService eventService;
    @Autowired RegistrationService registrationService;
    @Autowired EventRepository events;
    @Autowired RegistrationRepository registrations;
    @Autowired TestClock clock;
    @Autowired JdbcTemplate jdbc;

    private UUID eventId;

    @BeforeEach
    void createEventWithTenPlaces() {
        // The clock bean is shared with other test classes; start from a known instant before the deadline.
        clock.setTo(Instant.parse("2026-12-10T09:00:00Z"));
        Event event = eventService.createEvent("Concurrency workshop", CAPACITY, 0,
                Instant.parse("2026-12-20T18:00:00Z"), Instant.parse("2026-12-21T18:00:00Z"),
                Instant.parse("2026-12-21T21:00:00Z"), "ORG-01");
        eventId = event.getId();
    }

    @AfterEach
    void removeOwnData() {
        // SR-13 (EVR-38): the state-change records reference the entries, so they are removed first.
        jdbc.update("DELETE FROM state_change WHERE registration_id IN (SELECT id FROM registration WHERE event_id = ?)", eventId);
        registrations.deleteAll(registrations.findByEventIdOrderByRequestedAtAsc(eventId));
        events.deleteById(eventId);
    }

    /** AC1 + AC2: exactly 10 REGISTERED, and every request gets an answer without an unexpected error. */
    @Test
    void hundredConcurrentRequestsOnTenPlacesGiveExactlyTenRegistered() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(REQUESTS);
        CountDownLatch ready = new CountDownLatch(REQUESTS);
        CountDownLatch start = new CountDownLatch(1);
        Queue<Throwable> unexpectedErrors = new ConcurrentLinkedQueue<>();
        List<Future<?>> answers = new ArrayList<>();

        try {
            for (int i = 1; i <= REQUESTS; i++) {
                String studentId = String.format("S-%04d", 1000 + i);
                answers.add(pool.submit(() -> {
                    ready.countDown();
                    start.await();
                    try {
                        registrationService.register(eventId, studentId);
                    } catch (DomainException expectedRejection) {
                        // A business answer (e.g. EVENT_FULL) is a valid outcome, not an error.
                    } catch (Throwable unexpected) {
                        unexpectedErrors.add(unexpected);
                    }
                    return null;
                }));
            }
            assertThat(ready.await(30, TimeUnit.SECONDS)).as("all threads ready").isTrue();
            start.countDown();

            for (Future<?> answer : answers) {
                answer.get(60, TimeUnit.SECONDS); // every request gets an answer (AC2)
            }
        } finally {
            pool.shutdownNow();
        }

        assertThat(unexpectedErrors).as("unexpected errors (e.g. deadlock)").isEmpty();
        assertThat(countWithStatus(RegistrationStatus.REGISTERED))
                .as("REGISTERED entries for an event with %d places", CAPACITY)
                .isEqualTo(CAPACITY);
    }

    private long countWithStatus(RegistrationStatus status) {
        List<Registration> entries = registrations.findByEventIdOrderByRequestedAtAsc(eventId);
        return entries.stream().filter(r -> r.getStatus() == status).count();
    }
}
