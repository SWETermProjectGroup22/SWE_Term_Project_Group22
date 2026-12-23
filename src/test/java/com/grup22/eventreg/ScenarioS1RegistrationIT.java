package com.grup22.eventreg;

import com.grup22.eventreg.domain.RegistrationStatus;
import org.assertj.core.groups.Tuple;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static com.grup22.eventreg.TestLogin.asOrganizer;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * EVR-79: acceptance test of scenario S1, "Registration up to the last place, waiting list and deadline",
 * through the API. Source: Confluence page "Detailed Scenarios (S1-S3)", S1. Requirements: SR-3, SR-4,
 * SR-5, SR-6, SR-13, SR-14, SR-15, SR-18.
 *
 * The rules are already on main, so this is not a TDD cycle. The step numbers are those of the scenario.
 * C1b (the deadline passes while a request waits for the lock) is RegistrationLockDeadlineIT.
 */
class ScenarioS1RegistrationIT extends ScenarioSupport {

    private UUID e1;

    /** E1: capacity 2, no extra places, no entries. */
    @BeforeEach
    void initialState() throws Exception {
        clock.setTo(Instant.parse("2026-12-19T10:00:00Z"));
        e1 = createEvent("Acoustic workshop", 2);
    }

    // --- normal flow, steps 1 to 5 ----------------------------------------------------------------

    @Test
    void studentsRegisterUntilTheEventIsFullAndThenWaitInOrder() throws Exception {
        // Step 1 (SR-4)
        register(e1, "S-0001").andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("REGISTERED"))
                .andExpect(jsonPath("$.position", nullValue()));
        assertThat(entriesOf(e1)).containsExactly(registered("S-0001"));

        // Step 2 (SR-4): the last free place
        clock.setTo(Instant.parse("2026-12-19T10:01:00Z"));
        register(e1, "S-0002").andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("REGISTERED"));
        assertThat(entriesOf(e1)).containsExactly(registered("S-0001"), registered("S-0002"));

        // Step 3 (SR-6): the event is full
        clock.setTo(Instant.parse("2026-12-19T10:02:00Z"));
        register(e1, "S-0003").andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("WAITLISTED"))
                .andExpect(jsonPath("$.position").value(1));
        assertThat(entriesOf(e1)).containsExactly(
                registered("S-0001"), registered("S-0002"), waitlisted("S-0003", 1));

        // Step 4 (SR-5, A8): exactly at the deadline is still accepted
        clock.setTo(DEADLINE);
        register(e1, "S-0004").andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("WAITLISTED"))
                .andExpect(jsonPath("$.position").value(2));

        // Step 5 (SR-18)
        mvc.perform(get("/api/events/" + e1 + "/registrations").with(asOrganizer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].studentId", contains("S-0001", "S-0002", "S-0003", "S-0004")))
                .andExpect(jsonPath("$[*].status", contains("REGISTERED", "REGISTERED", "WAITLISTED", "WAITLISTED")))
                .andExpect(jsonPath("$[2].position").value(1))
                .andExpect(jsonPath("$[3].position").value(2));

        // Final state; SR-13: one record per entry, with the student as the actor
        assertThat(entriesOf(e1)).containsExactly(registered("S-0001"), registered("S-0002"),
                waitlisted("S-0003", 1), waitlisted("S-0004", 2));
        assertThat(recordsOf(e1)).containsExactlyInAnyOrder(
                tuple(null, RegistrationStatus.REGISTERED, "S-0001", null),
                tuple(null, RegistrationStatus.REGISTERED, "S-0002", null),
                tuple(null, RegistrationStatus.WAITLISTED, "S-0003", null),
                tuple(null, RegistrationStatus.WAITLISTED, "S-0004", null));
    }

    // --- exceptions E1a to E1f: nothing is stored or changed ----------------------------------------

    @Test
    void e1aARegisteredStudentCannotRegisterAgain() throws Exception {
        register(e1, "S-0001").andExpect(status().isCreated());

        assertRejectedWithoutAChange(e1, () -> register(e1, "S-0001"), 409, "DUPLICATE_REGISTRATION");
    }

    @Test
    void e1bAWaitlistedStudentCannotRegisterAgain() throws Exception {
        registerInTurn("S-0001", "S-0002", "S-0003");

        assertRejectedWithoutAChange(e1, () -> register(e1, "S-0003"), 409, "DUPLICATE_REGISTRATION");
    }

    @Test
    void e1cARequestOneSecondAfterTheDeadlineIsRejected() throws Exception {
        registerInTurn("S-0001", "S-0002", "S-0003", "S-0004");
        clock.setTo(DEADLINE.plusSeconds(1));

        assertRejectedWithoutAChange(e1, () -> register(e1, "S-0005"), 409, "REGISTRATION_CLOSED");
    }

    /** SRS 7.3: the deadline is checked before the duplicate rule. */
    @Test
    void e1dASecondRequestAfterTheDeadlineIsRejectedBecauseOfTheDeadline() throws Exception {
        registerInTurn("S-0001", "S-0002", "S-0003", "S-0004");
        clock.setTo(DEADLINE.plusSeconds(1));

        assertRejectedWithoutAChange(e1, () -> register(e1, "S-0001"), 409, "REGISTRATION_CLOSED");
    }

    @Test
    void e1eARequestForAnUnknownEventIsNotFound() throws Exception {
        long before = registrations.count();

        assertRejected(register(UUID.randomUUID(), "S-0001"), 404, "NOT_FOUND");

        assertThat(registrations.count()).isEqualTo(before);
    }

    @Test
    void e1fARequestWithoutALoginIsRejected() throws Exception {
        assertRejectedWithoutAChange(e1,
                () -> mvc.perform(post("/api/events/" + e1 + "/registrations")), 401, "UNAUTHENTICATED");
    }

    // --- concurrency ------------------------------------------------------------------------------

    /** C1a (SR-4, ADR-002): one place is free and two students register at the same moment. */
    @Test
    void c1aTwoRequestsAtTheSameTimeFillTheLastPlaceOnce() throws Exception {
        register(e1, "S-0001").andExpect(status().isCreated());

        List<Integer> answers = atTheSameTime(e1,
                () -> statusOf(register(e1, "S-0002")), () -> statusOf(register(e1, "S-0003")));

        assertThat(answers).containsExactly(201, 201);
        List<Tuple> entries = entriesOf(e1);
        assertThat(entries).hasSize(3).contains(registered("S-0001"));
        // Which of the two gets the place is not defined.
        assertThat(entries.contains(registered("S-0002"))
                ? entries.contains(waitlisted("S-0003", 1))
                : entries.contains(registered("S-0003")) && entries.contains(waitlisted("S-0002", 1)))
                .as("one of S-0002 and S-0003 is Registered, the other waits at position 1: %s", entries).isTrue();
    }

    private void registerInTurn(String... students) throws Exception {
        for (String student : students) {
            register(e1, student).andExpect(status().isCreated());
            clock.advance(Duration.ofMinutes(1));
        }
    }
}
