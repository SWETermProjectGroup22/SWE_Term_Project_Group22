package com.grup22.eventreg;

import com.grup22.eventreg.domain.Event;
import com.grup22.eventreg.service.EventService;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * EVR-30 / SR-17, first part: an event stores whether its extra places are opened. They are not opened
 * when the event is created (CR-1, client meeting #2, G6; decision table rule R4).
 * Opening them (POST /api/events/{eventId}/extra-places/open) follows test-first in the next PR.
 */
@SpringBootTest
@Import({TestcontainersConfiguration.class, TestClockConfiguration.class})
@Transactional
class ExtraPlacesOpenedIT {

    @Autowired EventService eventService;
    @Autowired EntityManager entityManager;

    @Test
    void extraPlacesOfANewEventAreNotOpened() {
        UUID eventId = eventService.createEvent("Board game evening", 2, 3,
                Instant.parse("2026-12-20T18:00:00Z"), Instant.parse("2026-12-21T18:00:00Z"),
                Instant.parse("2026-12-21T21:00:00Z"), "ORG-01").getId();
        entityManager.flush();
        entityManager.clear();

        Event stored = eventService.getEvent(eventId);

        assertThat(stored.isExtraPlacesOpened()).isFalse();
        assertThat(stored.getExtraCapacity()).isEqualTo(3);
        assertThat(openedInDatabase(eventId)).isFalse();
    }

    /** NFR-5: after a rollback, v0.1.0 inserts events without the columns it does not know. */
    @Test
    void eventInsertedWithoutTheNewColumnIsNotOpened() {
        UUID eventId = UUID.randomUUID();
        entityManager.createNativeQuery("""
                INSERT INTO event (id, title, capacity, registration_deadline, start_time, end_time, organizer_id)
                VALUES (:id, 'Poetry evening', 2, '2026-12-20T18:00:00Z', '2026-12-21T18:00:00Z',
                        '2026-12-21T21:00:00Z', 'ORG-01')
                """).setParameter("id", eventId).executeUpdate();

        assertThat(openedInDatabase(eventId)).isFalse();
        assertThat(eventService.getEvent(eventId).isExtraPlacesOpened()).isFalse();
    }

    private Boolean openedInDatabase(UUID eventId) {
        return (Boolean) entityManager.createNativeQuery(
                "SELECT extra_places_opened FROM event WHERE id = :id").setParameter("id", eventId).getSingleResult();
    }
}
