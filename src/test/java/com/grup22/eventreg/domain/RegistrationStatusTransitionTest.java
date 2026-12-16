package com.grup22.eventreg.domain;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * EVR-41 / SR-11, AC4: the domain allows exactly the changes of the entry state model
 * (SRS SR-11; state model in the team guide and SRS section 8):
 * Waitlisted -> Registered (promotion); Waitlisted or Registered -> Cancelled;
 * Registered -> Attended or NoShow. Every other pair, including a state to itself, is rejected.
 * All 25 pairs are checked, so a transition added by mistake is caught as well as a missing one.
 */
class RegistrationStatusTransitionTest {

    @Test
    void onlyTheChangesOfTheStateModelAreAllowed() {
        List<String> allowed = new ArrayList<>();
        for (RegistrationStatus from : RegistrationStatus.values()) {
            for (RegistrationStatus to : RegistrationStatus.values()) {
                if (from.canChangeTo(to)) {
                    allowed.add(from + " -> " + to);
                }
            }
        }

        assertThat(allowed).containsExactlyInAnyOrder(
                "WAITLISTED -> REGISTERED",
                "WAITLISTED -> CANCELLED",
                "REGISTERED -> CANCELLED",
                "REGISTERED -> ATTENDED",
                "REGISTERED -> NO_SHOW");
    }
}
