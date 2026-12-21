package com.grup22.eventreg;

import com.grup22.eventreg.domain.PlaceType;
import com.grup22.eventreg.domain.Registration;
import com.grup22.eventreg.domain.RegistrationStatus;
import com.grup22.eventreg.domain.StateChange;
import com.grup22.eventreg.domain.StateChangeRepository;
import com.grup22.eventreg.service.EventService;
import com.grup22.eventreg.service.RegistrationService;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * EVR-30 / SR-13 for SR-17 (A22): the state changes caused by the extra places are recorded.
 * A promotion at the opening adds WAITLISTED -> REGISTERED with the actor SYSTEM and the cause
 * "EXTRA_PLACES_OPENED by <organizer id>". A later request that takes a free extra place (R3) adds
 * null -> REGISTERED with the student as actor, like every new entry.
 * Source: A22 and the review of PR #51 (Ege, 21 Dec).
 *
 * The opening itself is not recorded when nobody is waiting (known limitation, Requirements Lead, 19 Dec).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, TestClockConfiguration.class})
@Transactional
class StateChangeOnOpeningIT {

    private static final Instant NOW = Instant.parse("2026-12-10T09:00:00Z");
    private static final Instant OPENED_AT = NOW.plusSeconds(600);
    private static final int EXTRA_CAPACITY = 2;

    @Autowired EventService eventService;
    @Autowired RegistrationService registrationService;
    @Autowired StateChangeRepository stateChanges;
    @Autowired TestClock clock;
    @Autowired EntityManager entityManager;
    @Autowired MockMvc mvc;

    private UUID eventId;

    /** One main place, already taken by S-0001, and two extra places that are not opened. */
    @BeforeEach
    void createEventWithFullMainPlaces() {
        clock.setTo(NOW);
        eventId = eventService.createEvent("Leadership workshop", 1, EXTRA_CAPACITY,
                Instant.parse("2026-12-20T18:00:00Z"), Instant.parse("2026-12-21T18:00:00Z"),
                Instant.parse("2026-12-21T21:00:00Z"), "ORG-01").getId();
        registrationService.register(eventId, "S-0001");
    }

    /** The TestClock bean is shared by all test classes: put it back so later tests are not affected. */
    @AfterEach
    void resetClock() {
        clock.setTo(NOW);
    }

    /**
     * Three entries wait for two extra places: one record for each promoted entry, none for the third.
     * ORG-02 opens the places of an event of ORG-01, so the cause must come from the login (ADR-003).
     */
    @Test
    void openingAddsOneSystemRecordForEachPromotedEntryWithTheOpeningAsCause() throws Exception {
        Registration first = registerAt("S-0101", 1);
        Registration second = registerAt("S-0102", 2);
        Registration third = registerAt("S-0103", 3);
        long before = storedRecords();
        clock.setTo(OPENED_AT);

        openExtraPlacesAs("ORG-02").andExpect(status().isOk());

        assertPromotionRecord(first, "EXTRA_PLACES_OPENED by ORG-02");
        assertPromotionRecord(second, "EXTRA_PLACES_OPENED by ORG-02");
        assertThat(recordsOf(third)).filteredOn(record -> record.getPreviousStatus() != null).isEmpty();
        assertThat(storedRecords()).isEqualTo(before + EXTRA_CAPACITY);
    }

    /** R3: the main places are full and an extra place is free after the opening. */
    @Test
    void registrationInAnOpenedExtraPlaceAddsOneRecordWithTheStudentAsActor() throws Exception {
        openExtraPlacesAs("ORG-01").andExpect(status().isOk());
        clock.setTo(OPENED_AT);

        Registration entry = registrationService.register(eventId, "S-0101");

        assertThat(entry.getPlace()).isEqualTo(PlaceType.EXTRA);
        assertThat(recordsOf(entry)).singleElement().satisfies(record -> {
            assertThat(record.getPreviousStatus()).isNull();
            assertThat(record.getNewStatus()).isEqualTo(RegistrationStatus.REGISTERED);
            assertThat(record.getChangedAt()).isEqualTo(OPENED_AT);
            assertThat(record.getActorId()).isEqualTo("S-0101");
            assertThat(record.getCause()).isNull();
        });
    }

    // --- guards: no state change, no record (pass at Red too) ------------------------------------

    @Test
    void openingWithoutWaitingEntriesAddsNoRecord() throws Exception {
        long before = storedRecords();

        openExtraPlacesAs("ORG-01").andExpect(status().isOk());

        assertThat(storedRecords()).isEqualTo(before);
    }

    /** The third entry still waits when the second opening is rejected, so a record would be possible. */
    @Test
    void rejectedSecondOpeningAddsNoRecord() throws Exception {
        registerAt("S-0101", 1);
        registerAt("S-0102", 2);
        registerAt("S-0103", 3);
        openExtraPlacesAs("ORG-01").andExpect(status().isOk());
        long before = storedRecords();

        openExtraPlacesAs("ORG-01").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EXTRA_PLACES_ALREADY_OPEN"));

        assertThat(storedRecords()).isEqualTo(before);
    }

    // --- helpers -----------------------------------------------------------------------------------

    private Registration registerAt(String studentId, int minutesLater) {
        clock.setTo(NOW.plusSeconds(60L * minutesLater));
        return registrationService.register(eventId, studentId);
    }

    private ResultActions openExtraPlacesAs(String organizerId) throws Exception {
        return mvc.perform(post("/api/events/{eventId}/extra-places/open", eventId)
                .with(TestLogin.asOrganizer(organizerId)));
    }

    private void assertPromotionRecord(Registration entry, String cause) {
        assertThat(recordsOf(entry)).filteredOn(record -> record.getPreviousStatus() != null)
                .singleElement().satisfies(record -> {
                    assertThat(record.getPreviousStatus()).isEqualTo(RegistrationStatus.WAITLISTED);
                    assertThat(record.getNewStatus()).isEqualTo(RegistrationStatus.REGISTERED);
                    assertThat(record.getChangedAt()).isEqualTo(OPENED_AT);
                    assertThat(record.getActorId()).isEqualTo(StateChange.SYSTEM);
                    assertThat(record.getCause()).isEqualTo(cause);
                });
    }

    /** Reads the stored rows, not objects in memory. */
    private List<StateChange> recordsOf(Registration entry) {
        entityManager.flush();
        entityManager.clear();
        return stateChanges.findByRegistrationId(entry.getId());
    }

    private long storedRecords() {
        entityManager.flush();
        entityManager.clear();
        return stateChanges.count();
    }
}
