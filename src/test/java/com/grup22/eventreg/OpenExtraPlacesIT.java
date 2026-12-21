package com.grup22.eventreg;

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
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static com.grup22.eventreg.TestLogin.asOrganizer;
import static com.grup22.eventreg.TestLogin.asStudent;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * EVR-30 / SR-17 (CR-1 4/4), cycle 1: an Organizer opens the extra places of an event.
 * Source: client meeting #2 (13 Dec, G6); Requirements Lead decisions of 17 Dec on EVR-30 (an opening
 * that cannot change anything is rejected); API names agreed on EVR-30, 18 Dec.
 *
 * Not in this cycle: filling the free extra places from the waiting list, R3 and C1-C6. Every event
 * here has free main places and no waiting entry, so those rules do not change the outcome.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, TestClockConfiguration.class})
@Transactional
class OpenExtraPlacesIT {

    private static final Instant NOW = Instant.parse("2026-12-10T09:00:00Z");

    @Autowired MockMvc mvc;
    @Autowired EventService eventService;
    @Autowired RegistrationService registrationService;
    @Autowired TestClock clock;
    @Autowired EntityManager entityManager;

    private UUID eventId;

    @BeforeEach
    void createEventWithExtraQuotaAndOneEntry() {
        clock.setTo(NOW);
        eventId = newEvent("Leadership workshop", 3);
        registrationService.register(eventId, "S-0001");
    }

    /** The TestClock bean is shared by all test classes: put it back so later tests are not affected. */
    @AfterEach
    void resetClock() {
        clock.setTo(NOW);
    }

    // --- opening -------------------------------------------------------------------------------

    /** Only the requested event is opened; its quota stays the same. */
    @Test
    void organizerOpensTheExtraPlacesOfOneEvent() throws Exception {
        UUID otherEvent = newEvent("Poetry evening", 3);

        open(eventId, asOrganizer())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(eventId.toString()))
                .andExpect(jsonPath("$.extraCapacity").value(3))
                .andExpect(jsonPath("$.extraPlacesOpened").value(true));

        assertThat(openedInDatabase(eventId)).isTrue();
        assertThat(openedInDatabase(otherEvent)).isFalse();
    }

    /** SR-17 says "an Organizer": also one who does not organize this event. */
    @Test
    void organizerOfAnotherEventCanOpenTheExtraPlaces() throws Exception {
        open(eventId, asOrganizer("ORG-02"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.extraPlacesOpened").value(true));

        assertThat(openedInDatabase(eventId)).isTrue();
    }

    // --- an opening that cannot change anything is rejected ------------------------------------

    @Test
    void openingAlreadyOpenedExtraPlacesIsRejectedAndChangesNothing() throws Exception {
        open(eventId, asOrganizer()).andExpect(status().isOk());
        String before = storedState();

        open(eventId, asOrganizer())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EXTRA_PLACES_ALREADY_OPEN"));

        assertThat(storedState()).isEqualTo(before);
        assertThat(openedInDatabase(eventId)).isTrue();
    }

    @Test
    void openingAnEventWithoutExtraQuotaIsRejectedAndChangesNothing() throws Exception {
        UUID withoutExtraQuota = newEvent("Film night", 0);
        String before = storedState();

        open(withoutExtraQuota, asOrganizer())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("NO_EXTRA_CAPACITY"));

        assertThat(storedState()).isEqualTo(before);
        assertThat(openedInDatabase(withoutExtraQuota)).isFalse();
    }

    // --- guards: pass at Red too (role table and getEvent already give these answers) ----------

    @Test
    void studentIsForbiddenAndNothingChanges() throws Exception {
        String before = storedState();

        open(eventId, asStudent("S-0001"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        assertThat(storedState()).isEqualTo(before);
    }

    @Test
    void openingAnUnknownEventIsNotFoundAndNothingChanges() throws Exception {
        String before = storedState();

        open(UUID.randomUUID(), asOrganizer())
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));

        assertThat(storedState()).isEqualTo(before);
    }

    // --- helpers -------------------------------------------------------------------------------

    private ResultActions open(UUID event, RequestPostProcessor login) throws Exception {
        return mvc.perform(post("/api/events/{eventId}/extra-places/open", event).with(login));
    }

    private UUID newEvent(String title, int extraCapacity) {
        return eventService.createEvent(title, 10, extraCapacity,
                Instant.parse("2026-12-20T18:00:00Z"), Instant.parse("2026-12-21T18:00:00Z"),
                Instant.parse("2026-12-21T21:00:00Z"), "ORG-01").getId();
    }

    private Boolean openedInDatabase(UUID event) {
        entityManager.flush();
        return (Boolean) entityManager.createNativeQuery(
                "SELECT extra_places_opened FROM event WHERE id = :id").setParameter("id", event).getSingleResult();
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
