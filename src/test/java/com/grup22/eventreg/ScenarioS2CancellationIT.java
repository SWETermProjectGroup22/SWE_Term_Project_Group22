package com.grup22.eventreg;

import com.grup22.eventreg.domain.RegistrationStatus;
import com.grup22.eventreg.domain.StateChange;
import org.assertj.core.groups.Tuple;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.ResultActions;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * EVR-79: acceptance test of scenario S2, "Cancellation with promotion of the next student", through the API.
 * Source: Confluence page "Detailed Scenarios (S1-S3)", S2. Requirements: SR-5, SR-7 (CR-2), SR-8,
 * SR-9 (CR-3), SR-11, SR-13, SR-15.
 *
 * The rules are already on main, so this is not a TDD cycle. The step numbers are those of the scenario.
 * C2a (two cancellations of the same entry) is CancellationConcurrencyIT; C2c is in ScenarioS3PriorityIT.
 */
class ScenarioS2CancellationIT extends ScenarioSupport {

    /** SR-9: the last instant at which a Student can cancel a Registered entry. */
    private static final Instant THREE_HOURS_BEFORE_THE_START = Instant.parse("2026-12-21T15:00:00Z");

    private UUID e1;
    private UUID s0001;
    private UUID s0002;
    private UUID s0003;
    private UUID s0004;

    /** The final state of S1, eight hours before the start; the registration deadline has passed. */
    @BeforeEach
    void initialState() throws Exception {
        clock.setTo(Instant.parse("2026-12-19T10:00:00Z"));
        e1 = createEvent("Acoustic workshop", 2);
        s0001 = registerOneMinuteLater(e1, "S-0001");
        s0002 = registerOneMinuteLater(e1, "S-0002");
        s0003 = registerOneMinuteLater(e1, "S-0003");
        s0004 = registerOneMinuteLater(e1, "S-0004");
        clock.setTo(Instant.parse("2026-12-21T10:00:00Z"));
        assertThat(entriesOf(e1)).containsExactly(registered("S-0001"), registered("S-0002"),
                waitlisted("S-0003", 1), waitlisted("S-0004", 2));
    }

    // --- normal flow, steps 1 to 4 ----------------------------------------------------------------

    @Test
    void theNextStudentIsPromotedWhenARegisteredStudentCancels() throws Exception {
        // Steps 1 and 2 (SR-7, SR-8): S-0003 gets the place in the same request, S-0004 moves up
        assertCancelled(cancelAsStudent(s0002, "S-0002"));
        assertThat(entriesOf(e1)).containsExactly(registered("S-0001"), cancelled("S-0002"),
                registered("S-0003"), waitlisted("S-0004", 1));

        // Step 3 (SR-13, A22)
        assertThat(changesAfterRegistration(s0002)).containsExactly(
                tuple(RegistrationStatus.REGISTERED, RegistrationStatus.CANCELLED, "S-0002", null));
        assertThat(changesAfterRegistration(s0003)).containsExactly(promotedAfterACancellationBy("S-0002"));

        // Step 4 (SR-7, SR-8): a cancelled Waitlisted entry frees no place
        assertCancelled(cancelAsOrganizer(s0004, "ORG-01"));

        // Final state
        assertThat(entriesOf(e1)).containsExactly(registered("S-0001"), cancelled("S-0002"),
                registered("S-0003"), cancelled("S-0004"));
        assertThat(changesAfterRegistration(s0004)).containsExactly(
                tuple(RegistrationStatus.WAITLISTED, RegistrationStatus.CANCELLED, "ORG-01", null));
        assertThat(recordsOf(e1)).as("4 registrations, 2 cancellations, 1 promotion").hasSize(7);
    }

    // --- accepted cases: E2b, E2d, E2f, E2i ---------------------------------------------------------

    /** CR-2 (EVR-48): any Organizer may cancel, not only the organizer of the event. */
    @Test
    void e2bAnOrganizerOfAnotherEventCanCancel() throws Exception {
        assertCancelled(cancelAsOrganizer(s0001, "ORG-02"));

        assertS0001IsCancelledAndS0003IsPromoted("ORG-02");
    }

    @Test
    void e2dAStudentCanCancelExactlyThreeHoursBeforeTheStart() throws Exception {
        clock.setTo(THREE_HOURS_BEFORE_THE_START);

        assertCancelled(cancelAsStudent(s0001, "S-0001"));

        assertS0001IsCancelledAndS0003IsPromoted("S-0001");
    }

    /** CR-3: the 3-hour limit does not apply to an Organizer. */
    @Test
    void e2fAnOrganizerCanCancelInTheLastThreeHours() throws Exception {
        clock.setTo(THREE_HOURS_BEFORE_THE_START.plusSeconds(1));

        assertCancelled(cancelAsOrganizer(s0001, "ORG-01"));

        assertS0001IsCancelledAndS0003IsPromoted("ORG-01");
    }

    /** A26: the limit of a Waitlisted entry is the event start. It frees no place, so nobody is promoted. */
    @Test
    void e2iAWaitlistedStudentCanCancelInTheLastThreeHours() throws Exception {
        clock.setTo(THREE_HOURS_BEFORE_THE_START.plusSeconds(1));

        assertCancelled(cancelAsStudent(s0004, "S-0004"));

        assertThat(entriesOf(e1)).containsExactly(registered("S-0001"), registered("S-0002"),
                waitlisted("S-0003", 1), cancelled("S-0004"));
        assertThat(changesAfterRegistration(s0003)).isEmpty();
    }

    // --- rejected cases: no entry changes and nobody is promoted ------------------------------------

    @Test
    void e2aAnotherStudentCannotCancel() throws Exception {
        assertRejectedWithoutAChange(e1, () -> cancelAsStudent(s0001, "S-0005"), 403, "FORBIDDEN");
    }

    @Test
    void e2cACancelledEntryCannotBeCancelledAgain() throws Exception {
        assertCancelled(cancelAsStudent(s0002, "S-0002"));

        assertRejectedWithoutAChange(e1, () -> cancelAsStudent(s0002, "S-0002"), 409, "INVALID_STATE_TRANSITION");
    }

    @Test
    void e2eAStudentCannotCancelOneSecondAfterTheLimit() throws Exception {
        clock.setTo(THREE_HOURS_BEFORE_THE_START.plusSeconds(1));

        assertRejectedWithoutAChange(e1, () -> cancelAsStudent(s0001, "S-0001"), 409, "CANCELLATION_CLOSED");
    }

    @Test
    void e2gACancellationWithoutALoginIsRejected() throws Exception {
        assertRejectedWithoutAChange(e1,
                () -> mvc.perform(post("/api/registrations/" + s0001 + "/cancel")), 401, "UNAUTHENTICATED");
    }

    /** SRS 7.3: the deadline is checked before the duplicate rule (SR-3, A5). */
    @Test
    void e2hACancelledStudentCannotRegisterAgainAfterTheDeadline() throws Exception {
        assertCancelled(cancelAsStudent(s0002, "S-0002"));

        assertRejectedWithoutAChange(e1, () -> register(e1, "S-0002"), 409, "REGISTRATION_CLOSED");
    }

    @Test
    void e2jAWaitlistedStudentCannotCancelAfterTheStart() throws Exception {
        clock.setTo(START.plusSeconds(1));

        assertRejectedWithoutAChange(e1, () -> cancelAsStudent(s0004, "S-0004"), 409, "CANCELLATION_CLOSED");
    }

    /** A25: the event start is the limit for an Organizer too. */
    @Test
    void e2kAnOrganizerCannotCancelAfterTheStart() throws Exception {
        clock.setTo(START.plusSeconds(1));

        assertRejectedWithoutAChange(e1, () -> cancelAsOrganizer(s0001, "ORG-01"), 409, "CANCELLATION_CLOSED");
    }

    // --- concurrency C2b: a cancellation and a registration at the same moment ------------------------

    /** The freed place goes to the waiting student, whichever request takes the event lock first. */
    @Test
    void c2bTheFreedPlaceGoesToTheWaitingStudentAndNotToANewRequest() throws Exception {
        clock.setTo(Instant.parse("2026-12-19T10:00:00Z"));
        UUID e3 = createEvent("Chess evening", 1);
        UUID holder = registerOneMinuteLater(e3, "S-0001");
        registerOneMinuteLater(e3, "S-0002");
        clock.advance(Duration.ofMinutes(1)); // the new request is later than the entries

        List<Integer> answers = atTheSameTime(e3,
                () -> statusOf(cancelAsStudent(holder, "S-0001")), () -> statusOf(register(e3, "S-0003")));

        assertThat(answers).containsExactly(200, 201);
        assertThat(entriesOf(e3)).containsExactly(
                cancelled("S-0001"), registered("S-0002"), waitlisted("S-0003", 1));
    }

    /** Variant: nobody waits, so the new request gets the place in either order. */
    @Test
    void c2bWithAnEmptyWaitingListTheNewRequestGetsTheFreedPlace() throws Exception {
        clock.setTo(Instant.parse("2026-12-19T10:00:00Z"));
        UUID e3 = createEvent("Chess evening", 1);
        UUID holder = registerOneMinuteLater(e3, "S-0001");
        clock.advance(Duration.ofMinutes(1)); // the new request is later than the entries

        List<Integer> answers = atTheSameTime(e3,
                () -> statusOf(cancelAsStudent(holder, "S-0001")), () -> statusOf(register(e3, "S-0003")));

        assertThat(answers).containsExactly(200, 201);
        assertThat(entriesOf(e3)).containsExactly(cancelled("S-0001"), registered("S-0003"));
    }

    // --- helpers ----------------------------------------------------------------------------------

    private UUID registerOneMinuteLater(UUID eventId, String studentId) throws Exception {
        clock.advance(Duration.ofMinutes(1));
        return idOf(register(eventId, studentId).andExpect(status().isCreated()));
    }

    private static void assertCancelled(ResultActions result) throws Exception {
        result.andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELLED"));
    }

    private static Tuple promotedAfterACancellationBy(String actorId) {
        return tuple(RegistrationStatus.WAITLISTED, RegistrationStatus.REGISTERED,
                StateChange.SYSTEM, "CANCELLATION by " + actorId);
    }

    private void assertS0001IsCancelledAndS0003IsPromoted(String cancelledBy) {
        assertThat(entriesOf(e1)).containsExactly(cancelled("S-0001"), registered("S-0002"),
                registered("S-0003"), waitlisted("S-0004", 1));
        assertThat(changesAfterRegistration(s0001)).containsExactly(
                tuple(RegistrationStatus.REGISTERED, RegistrationStatus.CANCELLED, cancelledBy, null));
        assertThat(changesAfterRegistration(s0003)).containsExactly(promotedAfterACancellationBy(cancelledBy));
    }
}
