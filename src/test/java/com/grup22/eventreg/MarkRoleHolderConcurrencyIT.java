package com.grup22.eventreg;

import com.grup22.eventreg.domain.Actor;
import com.grup22.eventreg.domain.EventRepository;
import com.grup22.eventreg.domain.PlaceType;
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
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * EVR-28 cycle 2 / SR-16: markings at the same time never fill more extra places than the extra quota
 * (ADR-002: marking a role-holder locks the event row first; ADR-005 point 3).
 *
 * No class-level @Transactional: every marking runs in its own committed transaction, as in
 * production. The test therefore removes its own data (like RegistrationConcurrencyIT).
 */
@SpringBootTest
@Import({TestcontainersConfiguration.class, TestClockConfiguration.class})
class MarkRoleHolderConcurrencyIT {

    private static final int EXTRA_CAPACITY = 3;
    private static final int WAITING = 10;

    @Autowired EventService eventService;
    @Autowired RegistrationService registrationService;
    @Autowired EventRepository events;
    @Autowired RegistrationRepository registrations;
    @Autowired JdbcTemplate jdbc;
    @Autowired TestClock clock;

    private UUID eventId;
    private final List<UUID> waiting = new ArrayList<>();

    @BeforeEach
    void createFullEventWithTenWaitlistedEntries() {
        clock.setTo(Instant.parse("2026-12-10T09:00:00Z"));
        eventId = eventService.createEvent("Stage crew meeting", 1, EXTRA_CAPACITY,
                Instant.parse("2026-12-20T18:00:00Z"), Instant.parse("2026-12-21T18:00:00Z"),
                Instant.parse("2026-12-21T21:00:00Z"), "ORG-01").getId();
        registrationService.register(eventId, "S-2000");
        for (int i = 1; i <= WAITING; i++) {
            waiting.add(registrationService.register(eventId, "S-" + (2000 + i)).getId());
        }
    }

    @AfterEach
    void removeOwnData() {
        // SR-13 (EVR-38): the state-change records reference the entries, so they are removed first.
        jdbc.update("DELETE FROM state_change WHERE registration_id IN (SELECT id FROM registration WHERE event_id = ?)", eventId);
        registrations.deleteAll(registrations.findByEventIdOrderByRequestedAtAsc(eventId));
        events.deleteById(eventId);
    }

    @Test
    void tenMarkingsAtTheSameTimeFillExactlyTheThreeExtraPlaces() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(WAITING);
        CountDownLatch ready = new CountDownLatch(WAITING);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<?>> markings = new ArrayList<>();
        try {
            for (UUID id : waiting) {
                markings.add(pool.submit(() -> {
                    ready.countDown();
                    start.await();
                    return registrationService.markRoleHolder(id, new Actor("ORG-01", Actor.Role.ORGANIZER));
                }));
            }
            assertThat(ready.await(30, TimeUnit.SECONDS)).as("all threads ready").isTrue();
            start.countDown();
            for (Future<?> marking : markings) {
                marking.get(60, TimeUnit.SECONDS); // rethrows an unexpected error, e.g. a deadlock
            }
        } finally {
            pool.shutdownNow();
        }

        assertThat(registrations.countByEventIdAndStatusAndPlace(
                eventId, RegistrationStatus.REGISTERED, PlaceType.EXTRA)).isEqualTo(EXTRA_CAPACITY);
        assertThat(registrations.countByEventIdAndStatus(eventId, RegistrationStatus.WAITLISTED))
                .isEqualTo(WAITING - EXTRA_CAPACITY);
        assertThat(registrations.findByEventIdOrderByRequestedAtAsc(eventId))
                .filteredOn(Registration::isRoleHolder).hasSize(WAITING);
    }
}
