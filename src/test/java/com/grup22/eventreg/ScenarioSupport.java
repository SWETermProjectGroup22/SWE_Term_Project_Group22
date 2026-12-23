package com.grup22.eventreg;

import com.grup22.eventreg.domain.EventRepository;
import com.grup22.eventreg.domain.Registration;
import com.grup22.eventreg.domain.RegistrationRepository;
import com.grup22.eventreg.domain.RegistrationStatus;
import com.grup22.eventreg.domain.StateChange;
import com.grup22.eventreg.domain.StateChangeRepository;
import com.jayway.jsonpath.JsonPath;
import org.assertj.core.groups.Tuple;
import org.junit.jupiter.api.AfterEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static com.grup22.eventreg.TestLogin.asOrganizer;
import static com.grup22.eventreg.TestLogin.asStudentOutsideTheDemoUsers;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * EVR-79: shared by the acceptance tests of scenarios S1 and S2: API calls, stored state and two requests
 * at the same time. The rules and the expected results stay in the test classes.
 *
 * Not @Transactional: every request commits, as on a deploy, and the data of the test is deleted after it.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, TestClockConfiguration.class})
abstract class ScenarioSupport {

    /** The instants of event E1 and E3 on the scenarios page. */
    static final Instant DEADLINE = Instant.parse("2026-12-20T18:00:00Z");
    static final Instant START = Instant.parse("2026-12-21T18:00:00Z");
    /** The instant that the other test classes start from. */
    private static final Instant SHARED_CLOCK = Instant.parse("2026-12-10T09:00:00Z");

    @Autowired MockMvc mvc;
    @Autowired EventRepository events;
    @Autowired RegistrationRepository registrations;
    @Autowired StateChangeRepository stateChanges;
    @Autowired TestClock clock;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager transactionManager;

    private final List<UUID> ownEvents = new ArrayList<>();

    /** The clock and the database are shared by all test classes. */
    @AfterEach
    void deleteOwnDataAndResetClock() {
        clock.setTo(SHARED_CLOCK);
        for (UUID id : ownEvents) {
            jdbc.update("DELETE FROM state_change WHERE registration_id IN (SELECT id FROM registration WHERE event_id = ?)", id);
            jdbc.update("DELETE FROM registration WHERE event_id = ?", id);
            jdbc.update("DELETE FROM event WHERE id = ?", id);
        }
    }

    // --- API calls --------------------------------------------------------------------------------

    /** An event of ORG-01 without extra places. */
    UUID createEvent(String title, int capacity) throws Exception {
        UUID id = idOf(mvc.perform(post("/api/events").contentType(MediaType.APPLICATION_JSON).content("""
                {"title": "%s", "capacity": %d, "extraCapacity": 0, "registrationDeadline": "%s",
                 "startTime": "%s", "endTime": "2026-12-21T21:00:00Z"}
                """.formatted(title, capacity, DEADLINE, START)).with(asOrganizer()))
                .andExpect(status().isCreated()));
        ownEvents.add(id);
        return id;
    }

    /** The scenario needs more students than the demo users (ADR-003), so all of them log in the same way. */
    ResultActions register(UUID eventId, String studentId) throws Exception {
        return mvc.perform(post("/api/events/" + eventId + "/registrations")
                .with(asStudentOutsideTheDemoUsers(studentId)));
    }

    ResultActions cancelAsStudent(UUID registrationId, String studentId) throws Exception {
        return mvc.perform(post("/api/registrations/" + registrationId + "/cancel")
                .with(asStudentOutsideTheDemoUsers(studentId)));
    }

    ResultActions cancelAsOrganizer(UUID registrationId, String organizerId) throws Exception {
        return mvc.perform(post("/api/registrations/" + registrationId + "/cancel").with(asOrganizer(organizerId)));
    }

    static int statusOf(ResultActions result) {
        return result.andReturn().getResponse().getStatus();
    }

    static UUID idOf(ResultActions result) throws Exception {
        return UUID.fromString(JsonPath.read(result.andReturn().getResponse().getContentAsString(), "$.id"));
    }

    /** SR-14: the error body has the code and a message. */
    static void assertRejected(ResultActions result, int httpStatus, String code) throws Exception {
        result.andExpect(status().is(httpStatus))
                .andExpect(jsonPath("$.code").value(code))
                .andExpect(jsonPath("$.message").isNotEmpty());
    }

    // --- stored state -----------------------------------------------------------------------------

    static Tuple registered(String studentId) {
        return tuple(studentId, RegistrationStatus.REGISTERED, null);
    }

    static Tuple waitlisted(String studentId, int position) {
        return tuple(studentId, RegistrationStatus.WAITLISTED, position);
    }

    static Tuple cancelled(String studentId) {
        return tuple(studentId, RegistrationStatus.CANCELLED, null);
    }

    /** Student, status and waiting-list position of every entry, in request-time order. */
    List<Tuple> entriesOf(UUID eventId) {
        return registrations.findByEventIdOrderByRequestedAtAsc(eventId).stream()
                .map(e -> tuple(e.getStudentId(), e.getStatus(), e.getStatus() == RegistrationStatus.WAITLISTED
                        ? registrations.waitingListPosition(e.getId()) : null))
                .toList();
    }

    /** Previous status, new status, actor and cause of every record of the event (SR-13). */
    List<Tuple> recordsOf(UUID eventId) {
        return registrations.findByEventIdOrderByRequestedAtAsc(eventId).stream()
                .map(Registration::getId)
                .flatMap(id -> stateChanges.findByRegistrationId(id).stream())
                .map(ScenarioSupport::asTuple)
                .toList();
    }

    /** The records of one entry without the one of its registration. */
    List<Tuple> changesAfterRegistration(UUID registrationId) {
        return stateChanges.findByRegistrationId(registrationId).stream()
                .filter(change -> change.getPreviousStatus() != null)
                .map(ScenarioSupport::asTuple)
                .toList();
    }

    private static Tuple asTuple(StateChange change) {
        return tuple(change.getPreviousStatus(), change.getNewStatus(), change.getActorId(), change.getCause());
    }

    /** Sends the request and checks the error and that no entry and no record of the event changed. */
    void assertRejectedWithoutAChange(UUID eventId, Callable<ResultActions> request, int httpStatus, String code)
            throws Exception {
        List<Tuple> entries = entriesOf(eventId);
        List<Tuple> records = recordsOf(eventId);

        assertRejected(request.call(), httpStatus, code);

        assertThat(entriesOf(eventId)).isEqualTo(entries);
        assertThat(recordsOf(eventId)).containsExactlyInAnyOrderElementsOf(records);
    }

    // --- concurrency ------------------------------------------------------------------------------

    /**
     * Both requests wait for the event lock before either of them can go on, so they really compete.
     * The answers are in the order of the arguments.
     */
    List<Integer> atTheSameTime(UUID eventId, Callable<Integer> first, Callable<Integer> second) throws Exception {
        ExecutorService callers = Executors.newFixedThreadPool(2);
        try {
            List<Future<Integer>> answers = new TransactionTemplate(transactionManager).execute(lockHolder -> {
                events.findByIdForUpdate(eventId).orElseThrow();
                List<Future<Integer>> pending = List.of(callers.submit(first), callers.submit(second));
                waitUntilTwoSessionsWaitForALock();
                return pending;
            }); // commit: the lock is released here
            return List.of(answers.get(0).get(20, TimeUnit.SECONDS), answers.get(1).get(20, TimeUnit.SECONDS));
        } finally {
            callers.shutdownNow();
        }
    }

    /** Every poll uses its own transaction: PostgreSQL keeps one view of pg_stat_activity per transaction. */
    private void waitUntilTwoSessionsWaitForALock() {
        TransactionTemplate poll = new TransactionTemplate(transactionManager);
        poll.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (System.nanoTime() < until) {
            Integer waiting = poll.execute(status -> jdbc.queryForObject("SELECT count(*) FROM pg_stat_activity "
                    + "WHERE datname = current_database() AND wait_event_type = 'Lock'", Integer.class));
            if (waiting != null && waiting >= 2) {
                return;
            }
            try {
                Thread.sleep(20);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new AssertionError("interrupted while waiting for the requests to block", e);
            }
        }
        throw new AssertionError("two requests were not waiting for the event lock within 10 s");
    }
}
