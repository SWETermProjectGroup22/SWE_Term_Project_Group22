package com.grup22.eventreg;

import com.grup22.eventreg.domain.EventRepository;
import com.grup22.eventreg.domain.PlaceType;
import com.grup22.eventreg.domain.Registration;
import com.grup22.eventreg.domain.RegistrationRepository;
import com.grup22.eventreg.domain.RegistrationStatus;
import com.grup22.eventreg.domain.StateChange;
import com.grup22.eventreg.domain.StateChangeRepository;
import com.jayway.jsonpath.JsonPath;
import org.assertj.core.groups.Tuple;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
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

import java.time.Duration;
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
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * EVR-76: acceptance test of scenario S3, "Priority (role-holder) registration on a full event" (CR-1),
 * through the API. Source: Confluence page "Detailed Scenarios (S1-S3)", S3; decision table "Place
 * assignment (CR-1)", rules R2, R4, R5, C3 and C5. Requirements: SR-6, SR-8, SR-16, SR-17, SR-13.
 *
 * The rules are already on main, so this is not a TDD cycle. The step numbers are those of the scenario.
 * The concurrency tests check the final state, never the order (ADR-002).
 *
 * The class is not @Transactional: every request commits, as on a deploy, and the test deletes its own data.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, TestClockConfiguration.class})
class ScenarioS3PriorityIT {

    private static final Instant START_OF_SCENARIO = Instant.parse("2026-12-19T10:00:00Z");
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
    private UUID eventId;

    /** E2: capacity 2, extra quota 1, extra places not opened; S-0101 and S-0102 are in the main places. */
    @BeforeEach
    void initialState() throws Exception {
        clock.setTo(START_OF_SCENARIO);
        eventId = idOf(createEvent("\"extraCapacity\": 1,").andExpect(status().isCreated()));
        ownEvents.add(eventId);
        for (String student : List.of("S-0101", "S-0102")) {
            register(student).andExpect(status().isCreated())
                    .andExpect(jsonPath("$.status").value("REGISTERED"))
                    .andExpect(jsonPath("$.place").value("MAIN"));
            clock.advance(Duration.ofMinutes(1)); // different request times, so the order of entries() is defined
        }
    }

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

    // --- normal flow, steps 1 to 6 ----------------------------------------------------------------

    @Test
    void roleHoldersGetTheExtraPlaceOnAFullEvent() throws Exception {
        // Step 1 (R4): the main places are full; the free extra place is not given to an unmarked student.
        UUID s0103 = waitlisted("S-0103", 1);
        assertRegistered(2, 0);

        // Step 2 (R4, SR-6)
        UUID s0104 = waitlisted("S-0104", 2);

        // Step 3 (R2, SR-16): the marked entry takes the extra place at once.
        mark(s0104).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REGISTERED"))
                .andExpect(jsonPath("$.place").value("EXTRA"))
                .andExpect(jsonPath("$.roleHolder").value(true))
                .andExpect(jsonPath("$.position", nullValue()));
        assertRegistered(2, 1);
        assertWaitingInOrder(s0103);
        assertPromotedBySystem(s0104, "ROLE_HOLDER_MARKED by ORG-01"); // SR-13, A22

        // Step 4 (R5, SR-6 as changed by CR-1): no free extra place, so S-0105 waits, but ahead of S-0103.
        UUID s0105 = waitlisted("S-0105", 2);
        mark(s0105).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("WAITLISTED"))
                .andExpect(jsonPath("$.position").value(1))
                .andExpect(jsonPath("$.place", nullValue()));
        assertWaitingInOrder(s0105, s0103);

        // Step 5 (C3, SR-8): the freed extra place goes to the first waiting role-holder.
        cancel(s0104, "S-0104").andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.place").value("EXTRA")); // step 6: the place it held
        assertPromotedBySystem(s0105, "CANCELLATION by S-0104");

        // Step 6 and the final state of the scenario: the list shows the place type of each entry.
        assertThat(entries()).containsExactly(
                tuple("S-0101", RegistrationStatus.REGISTERED, PlaceType.MAIN, false),
                tuple("S-0102", RegistrationStatus.REGISTERED, PlaceType.MAIN, false),
                tuple("S-0103", RegistrationStatus.WAITLISTED, null, false),
                tuple("S-0104", RegistrationStatus.CANCELLED, PlaceType.EXTRA, true),
                tuple("S-0105", RegistrationStatus.REGISTERED, PlaceType.EXTRA, true));
        assertRegistered(2, 1);
        mvc.perform(get("/api/events/" + eventId + "/registrations").with(asOrganizer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(5))
                .andExpect(jsonPath("$[0].place").value("MAIN"))
                .andExpect(jsonPath("$[1].place").value("MAIN"))
                .andExpect(jsonPath("$[3].studentId").value("S-0105"))
                .andExpect(jsonPath("$[3].place").value("EXTRA"))
                .andExpect(jsonPath("$[4].studentId").value("S-0103"))
                .andExpect(jsonPath("$[4].place", nullValue()))
                .andExpect(jsonPath("$[4].position").value(1));
    }

    // --- exceptions E3a to E3e --------------------------------------------------------------------

    @Test
    void e3aAStudentCannotMarkAnEntry() throws Exception {
        UUID s0103 = waitlisted("S-0103", 1);
        List<Object> before = storedState();

        mvc.perform(post("/api/registrations/" + s0103 + "/role-holder").with(asStudentOutsideTheDemoUsers("S-0103")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"))
                .andExpect(jsonPath("$.message").isNotEmpty());

        assertThat(storedState()).isEqualTo(before);
    }

    @Test
    void e3bAMarkedEntryInAMainPlaceKeepsItsPlace() throws Exception {
        UUID s0103 = waitlisted("S-0103", 1);
        UUID s0101 = registrations.findByEventIdOrderByRequestedAtAsc(eventId).getFirst().getId();

        mark(s0101).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REGISTERED"))
                .andExpect(jsonPath("$.place").value("MAIN"))
                .andExpect(jsonPath("$.roleHolder").value(true));

        assertRegistered(2, 0);
        assertWaitingInOrder(s0103);
        assertThat(stateChanges.findByRegistrationId(s0101)).hasSize(1); // only the registration
    }

    @Test
    void e3cASecondUnmarkedStudentDoesNotTakeTheFreeExtraPlaceEither() throws Exception {
        UUID s0103 = waitlisted("S-0103", 1);
        UUID s0105 = waitlisted("S-0105", 2);

        assertRegistered(2, 0);
        assertWaitingInOrder(s0103, s0105);
    }

    @Test
    void e3dANegativeExtraQuotaIsRejectedAndZeroAndThreeAreAccepted() throws Exception {
        long before = events.count();
        createEvent("\"extraCapacity\": -1,").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("EXTRA_CAPACITY_INVALID"));
        assertThat(events.count()).isEqualTo(before);

        for (int quota : new int[] {0, 3}) {
            UUID accepted = idOf(createEvent("\"extraCapacity\": " + quota + ",").andExpect(status().isCreated()));
            ownEvents.add(accepted);
            assertThat(events.findById(accepted).orElseThrow().getExtraCapacity()).isEqualTo(quota);
        }
    }

    @Test
    void e3eAnEventWithoutAnExtraQuotaIsRejected() throws Exception {
        long before = events.count();

        createEvent("").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        assertThat(events.count()).isEqualTo(before);
    }

    // --- concurrency ------------------------------------------------------------------------------

    /** C3a: two entries are marked at the same moment, but only one extra place is free. */
    @Test
    void c3aTwoMarkingsAtTheSameTimeFillTheLastExtraPlaceOnce() throws Exception {
        UUID a = waitlisted("S-0103", 1);
        UUID b = waitlisted("S-0104", 2);
        UUID c = waitlisted("S-0105", 3);

        List<Integer> answers = atTheSameTime(() -> statusOf(mark(a)), () -> statusOf(mark(b)));

        assertThat(answers).containsExactly(200, 200);
        assertRegistered(2, 1);
        boolean aHasThePlace = entry(a).getStatus() == RegistrationStatus.REGISTERED;
        assertThat(entry(aHasThePlace ? a : b).getPlace()).isEqualTo(PlaceType.EXTRA);
        assertThat(List.of(entry(a).isRoleHolder(), entry(b).isRoleHolder())).containsExactly(true, true);
        assertWaitingInOrder(aHasThePlace ? b : a, c); // R5: the other role-holder is ahead of C
    }

    /**
     * C2c (C5, R4): the extra place is freed, no role-holder waits and the extra places are not opened.
     * It stays free, also when an unmarked student registers at the same moment.
     */
    @Test
    void c2cAFreedExtraPlaceIsNotTakenByAnUnmarkedRequestAtTheSameTime() throws Exception {
        UUID s0103 = waitlisted("S-0103", 1);
        UUID s0104 = waitlisted("S-0104", 2);
        mark(s0104).andExpect(jsonPath("$.place").value("EXTRA"));
        clock.advance(Duration.ofMinutes(1));

        List<Integer> answers = atTheSameTime(
                () -> statusOf(cancel(s0104, "S-0104")), () -> statusOf(register("S-0105")));

        assertThat(answers).containsExactly(200, 201);
        assertThat(entries()).containsExactly(
                tuple("S-0101", RegistrationStatus.REGISTERED, PlaceType.MAIN, false),
                tuple("S-0102", RegistrationStatus.REGISTERED, PlaceType.MAIN, false),
                tuple("S-0103", RegistrationStatus.WAITLISTED, null, false),
                tuple("S-0104", RegistrationStatus.CANCELLED, PlaceType.EXTRA, true),
                tuple("S-0105", RegistrationStatus.WAITLISTED, null, false));
        assertRegistered(2, 0);
        assertThat(registrations.waitingListPosition(s0103)).isEqualTo(1);
    }

    /**
     * Both requests wait for the event lock before either of them can go on, so they really compete.
     * The answers are in the order of the arguments.
     */
    private List<Integer> atTheSameTime(Callable<Integer> first, Callable<Integer> second) throws Exception {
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

    // --- stored state -----------------------------------------------------------------------------

    private Registration entry(UUID registrationId) {
        return registrations.findById(registrationId).orElseThrow();
    }

    /** Student, status, place and mark of every entry, in request-time order. */
    private List<Tuple> entries() {
        return registrations.findByEventIdOrderByRequestedAtAsc(eventId).stream()
                .map(e -> tuple(e.getStudentId(), e.getStatus(), e.getPlace(), e.isRoleHolder())).toList();
    }

    /** The entries and the number of their state-change records. */
    private List<Object> storedState() {
        Long records = jdbc.queryForObject("SELECT count(*) FROM state_change WHERE registration_id IN "
                + "(SELECT id FROM registration WHERE event_id = ?)", Long.class, eventId);
        return List.of(entries(), records);
    }

    private void assertRegistered(long inMainPlaces, long inExtraPlaces) {
        assertThat(registrations.countByEventIdAndStatusAndPlace(eventId, RegistrationStatus.REGISTERED, PlaceType.MAIN))
                .as("Registered in main places").isEqualTo(inMainPlaces);
        assertThat(registrations.countByEventIdAndStatusAndPlace(eventId, RegistrationStatus.REGISTERED, PlaceType.EXTRA))
                .as("Registered in extra places").isEqualTo(inExtraPlaces);
    }

    /** Exactly these entries wait, in this order. */
    private void assertWaitingInOrder(UUID... expected) {
        assertThat(registrations.countByEventIdAndStatus(eventId, RegistrationStatus.WAITLISTED)).isEqualTo(expected.length);
        for (int i = 0; i < expected.length; i++) {
            assertThat(entry(expected[i]).getStatus()).isEqualTo(RegistrationStatus.WAITLISTED);
            assertThat(registrations.waitingListPosition(expected[i])).isEqualTo(i + 1);
        }
    }

    private void assertPromotedBySystem(UUID registrationId, String cause) {
        assertThat(stateChanges.findByRegistrationId(registrationId))
                .filteredOn(change -> change.getPreviousStatus() == RegistrationStatus.WAITLISTED)
                .extracting(StateChange::getNewStatus, StateChange::getActorId, StateChange::getCause)
                .containsExactly(tuple(RegistrationStatus.REGISTERED, StateChange.SYSTEM, cause));
    }

    // --- API calls --------------------------------------------------------------------------------

    /** One minute later, the student registers and is waitlisted at the given position. */
    private UUID waitlisted(String studentId, int position) throws Exception {
        clock.advance(Duration.ofMinutes(1));
        return idOf(register(studentId).andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("WAITLISTED"))
                .andExpect(jsonPath("$.position").value(position))
                .andExpect(jsonPath("$.place", nullValue())));
    }

    /** S-0101 to S-0105 are not demo users (ADR-003). */
    private ResultActions register(String studentId) throws Exception {
        return mvc.perform(post("/api/events/" + eventId + "/registrations")
                .with(asStudentOutsideTheDemoUsers(studentId)));
    }

    private ResultActions mark(UUID registrationId) throws Exception {
        return mvc.perform(post("/api/registrations/" + registrationId + "/role-holder").with(asOrganizer()));
    }

    /** The owning student cancels. */
    private ResultActions cancel(UUID registrationId, String studentId) throws Exception {
        return mvc.perform(post("/api/registrations/" + registrationId + "/cancel")
                .with(asStudentOutsideTheDemoUsers(studentId)));
    }

    private ResultActions createEvent(String extraCapacityField) throws Exception {
        return mvc.perform(post("/api/events").contentType(MediaType.APPLICATION_JSON).content("""
                {"title": "Leadership workshop", "capacity": 2, %s
                 "registrationDeadline": "2026-12-20T18:00:00Z",
                 "startTime": "2026-12-21T18:00:00Z", "endTime": "2026-12-21T21:00:00Z"}
                """.formatted(extraCapacityField)).with(asOrganizer()));
    }

    private static int statusOf(ResultActions result) {
        return result.andReturn().getResponse().getStatus();
    }

    private static UUID idOf(ResultActions result) throws Exception {
        return UUID.fromString(JsonPath.read(result.andReturn().getResponse().getContentAsString(), "$.id"));
    }
}
