package com.grup22.eventreg;

import com.grup22.eventreg.domain.Actor;
import com.grup22.eventreg.domain.Event;
import com.grup22.eventreg.domain.PlaceType;
import com.grup22.eventreg.domain.Registration;
import com.grup22.eventreg.domain.RegistrationRepository;
import com.grup22.eventreg.domain.RegistrationStatus;
import com.grup22.eventreg.service.EventService;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static com.grup22.eventreg.TestLogin.asOrganizer;
import static com.grup22.eventreg.TestLogin.asStudent;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * EVR-50 / SR-12 (US-12 AC2, AC4): an Organizer gets a summary of an event with its capacity and the
 * number of entries in each of the states Registered, Waitlisted, Attended and NoShow. Cancelled
 * entries are not counted (Requirements Lead, 16 Dec). Cycle 1 covers AC1-AC5 of the card, cycle 2
 * the extra quota and the split into main and extra places (AC6). Cycle 3 (EVR-64) adds whether the
 * extra places are opened (SR-17).
 *
 * The entries are stored through the repository, because marking attendance (SR-10, EVR-51) is not on
 * main yet. Each state has a different count, so a swapped field cannot pass.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, TestClockConfiguration.class})
@Transactional
class EventSummaryIT {

    private static final Instant NOW = Instant.parse("2026-12-10T09:00:00Z");
    private static final int CAPACITY = 10;
    private static final Actor ORGANIZER = new Actor("ORG-01", Actor.Role.ORGANIZER);

    @Autowired MockMvc mvc;
    @Autowired EventService eventService;
    @Autowired RegistrationRepository registrations;
    @Autowired TestClock clock;
    @Autowired EntityManager entityManager;

    private UUID eventId;
    private int nextStudent;

    @BeforeEach
    void createEvent() {
        clock.setTo(NOW);
        eventId = newEvent("Board game night", 0);
    }

    /** The TestClock bean is shared by all test classes: put it back so later tests are not affected. */
    @AfterEach
    void resetClock() {
        clock.setTo(NOW);
    }

    /** AC1. The second event has entries too, so a count over all events would be wrong. */
    @Test
    void summaryHasTheCapacityAndTheNumberOfEntriesInEachState() throws Exception {
        storeEntriesInEveryState();
        storeEntries(newEvent("Poetry evening", 0), RegistrationStatus.REGISTERED, 2);

        mvc.perform(get("/api/events/" + eventId + "/summary").with(asOrganizer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.eventId").value(eventId.toString()))
                .andExpect(jsonPath("$.capacity").value(CAPACITY))
                .andExpect(jsonPath("$.registered").value(4))
                .andExpect(jsonPath("$.waitlisted").value(3))
                .andExpect(jsonPath("$.attended").value(2))
                .andExpect(jsonPath("$.noShow").value(1))
                .andExpect(jsonPath("$.cancelled").doesNotExist());
    }

    /** AC2. */
    @Test
    void summaryOfAnEventWithoutEntriesHasTheCapacityAndZeros() throws Exception {
        mvc.perform(get("/api/events/" + eventId + "/summary").with(asOrganizer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.capacity").value(CAPACITY))
                .andExpect(jsonPath("$.registered").value(0))
                .andExpect(jsonPath("$.waitlisted").value(0))
                .andExpect(jsonPath("$.attended").value(0))
                .andExpect(jsonPath("$.noShow").value(0));
    }

    /** AC3. */
    @Test
    void summaryOfAnUnknownEventIsNotFound() throws Exception {
        mvc.perform(get("/api/events/" + UUID.randomUUID() + "/summary").with(asOrganizer()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    /** AC4 (SR-15). Guard: the role table denies every path that is not listed, so it passes at Red. */
    @Test
    void studentCannotSeeTheSummary() throws Exception {
        mvc.perform(get("/api/events/" + eventId + "/summary").with(asStudent("S-0001")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    /**
     * AC4 (SR-12 "an Organizer", SR-15). Guard, added after the review of PR #40: an Organizer who does
     * not organize the event also gets the summary. The role table allows every Organizer, so this test
     * passes without a code change; it shows that this is intended.
     */
    @Test
    void organizerOfAnotherEventCanSeeTheSummary() throws Exception {
        storeEntriesInEveryState();

        mvc.perform(get("/api/events/" + eventId + "/summary").with(asOrganizer("ORG-02")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.eventId").value(eventId.toString()))
                .andExpect(jsonPath("$.registered").value(4));
    }

    /** AC5. Guard: the skeleton changes nothing either, so it passes at Red. */
    @Test
    void requestingTheSummaryChangesNoEntryAndNoEvent() throws Exception {
        storeEntriesInEveryState();
        String before = storedState();

        mvc.perform(get("/api/events/" + eventId + "/summary").with(asOrganizer()))
                .andExpect(status().isOk());

        assertThat(storedState()).isEqualTo(before);
    }

    // --- cycle 2: extra quota and place type (AC6, CR-1) -----------------------------------------

    /**
     * Only Registered entries are split. The Attended and Cancelled entries in extra places must not be
     * counted as Registered, and the other event shows that the split is made per event.
     */
    @Test
    void summaryShowsTheExtraQuotaAndSplitsTheRegisteredEntriesByPlace() throws Exception {
        UUID event = newEvent("Leadership workshop", 3);
        storeEntries(event, RegistrationStatus.REGISTERED, PlaceType.MAIN, 4);
        storeEntries(event, RegistrationStatus.REGISTERED, PlaceType.EXTRA, 2);
        storeEntries(event, RegistrationStatus.ATTENDED, PlaceType.EXTRA, 1);
        storeEntries(event, RegistrationStatus.CANCELLED, PlaceType.EXTRA, 1);
        storeEntries(eventId, RegistrationStatus.REGISTERED, PlaceType.EXTRA, 1);

        mvc.perform(get("/api/events/" + event + "/summary").with(asOrganizer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.capacity").value(CAPACITY))
                .andExpect(jsonPath("$.extraCapacity").value(3))
                .andExpect(jsonPath("$.registeredMain").value(4))
                .andExpect(jsonPath("$.registeredExtra").value(2))
                .andExpect(jsonPath("$.registered").value(6))
                .andExpect(jsonPath("$.attended").value(1));
    }

    /** With no entry in an extra place the main count equals the Registered count. */
    @Test
    void registeredEntriesInMainPlacesOnlyGiveZeroInExtraPlaces() throws Exception {
        storeEntriesInEveryState();

        mvc.perform(get("/api/events/" + eventId + "/summary").with(asOrganizer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.extraCapacity").value(0))
                .andExpect(jsonPath("$.registered").value(4))
                .andExpect(jsonPath("$.registeredMain").value(4))
                .andExpect(jsonPath("$.registeredExtra").value(0));
    }

    // --- cycle 3: whether the extra places are opened (EVR-64 AC1, SR-12, SR-17) -----------------

    /** An event with an extra quota that is not opened yet. */
    @Test
    void summaryShowsThatTheExtraPlacesAreNotOpened() throws Exception {
        UUID event = newEvent("Leadership workshop", 3);

        mvc.perform(get("/api/events/" + event + "/summary").with(asOrganizer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.extraCapacity").value(3))
                .andExpect(jsonPath("$.extraPlacesOpened").value(false));
    }

    /**
     * After the opening the flag is true. The waiting entry is promoted to an extra place by the opening
     * (SR-17), so the flag and the counts of the same summary agree. The other event is not opened.
     */
    @Test
    void summaryShowsThatTheExtraPlacesAreOpened() throws Exception {
        UUID event = newEvent("Leadership workshop", 3);
        UUID other = newEvent("Poetry evening", 3);
        storeEntries(event, RegistrationStatus.REGISTERED, PlaceType.MAIN, CAPACITY);
        storeEntries(event, RegistrationStatus.WAITLISTED, 1);

        eventService.openExtraPlaces(event, ORGANIZER);

        mvc.perform(get("/api/events/" + event + "/summary").with(asOrganizer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.extraPlacesOpened").value(true))
                .andExpect(jsonPath("$.registeredExtra").value(1))
                .andExpect(jsonPath("$.waitlisted").value(0));
        mvc.perform(get("/api/events/" + other + "/summary").with(asOrganizer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.extraPlacesOpened").value(false));
    }

    // --- helpers --------------------------------------------------------------------------------

    private UUID newEvent(String title, int extraCapacity) {
        Event event = eventService.createEvent(title, CAPACITY, extraCapacity,
                Instant.parse("2026-12-20T18:00:00Z"), Instant.parse("2026-12-21T18:00:00Z"),
                Instant.parse("2026-12-21T21:00:00Z"), "ORG-01");
        return event.getId();
    }

    private void storeEntriesInEveryState() {
        storeEntries(eventId, RegistrationStatus.REGISTERED, 4);
        storeEntries(eventId, RegistrationStatus.WAITLISTED, 3);
        storeEntries(eventId, RegistrationStatus.ATTENDED, 2);
        storeEntries(eventId, RegistrationStatus.NO_SHOW, 1);
        storeEntries(eventId, RegistrationStatus.CANCELLED, 5);
    }

    /** A Waitlisted entry has no place; the other entries hold or held a main place (ADR-005). */
    private void storeEntries(UUID event, RegistrationStatus status, int count) {
        storeEntries(event, status, status == RegistrationStatus.WAITLISTED ? null : PlaceType.MAIN, count);
    }

    private void storeEntries(UUID event, RegistrationStatus status, PlaceType place, int count) {
        for (int i = 0; i < count; i++) {
            String studentId = "S-%04d".formatted(++nextStudent);
            registrations.save(new Registration(event, studentId, status, place, NOW.plusSeconds(nextStudent)));
        }
        registrations.flush();
    }

    /** The stored rows of both tables as text; flush and clear, so the database is read. */
    private String storedState() {
        entityManager.flush();
        entityManager.clear();
        List<?> events = entityManager.createNativeQuery(
                "SELECT CAST(e AS text) FROM event e ORDER BY e.id").getResultList();
        List<?> entries = entityManager.createNativeQuery(
                "SELECT CAST(r AS text) FROM registration r ORDER BY r.id").getResultList();
        return events + "\n" + entries;
    }
}
