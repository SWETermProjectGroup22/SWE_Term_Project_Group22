package com.grup22.eventreg.domain;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface RegistrationRepository extends JpaRepository<Registration, UUID> {

    List<Registration> findByEventIdOrderByRequestedAtAsc(UUID eventId);

    /**
     * The event's registration list (EVR-29, AC1 and AC2 on the list): entries that are not Waitlisted in
     * request-time order, then the Waitlisted entries in waiting-list order, role-holders first, then
     * requested_at, then request_seq (the same order as SR-6 and SR-8).
     */
    @Query(value = """
            SELECT *
            FROM registration
            WHERE event_id = :eventId
            ORDER BY (status = 'WAITLISTED'),
                     CASE WHEN status = 'WAITLISTED' THEN role_holder END DESC,
                     requested_at, request_seq
            """, nativeQuery = true)
    List<Registration> findByEventIdInListOrder(@Param("eventId") UUID eventId);

    /** Any entry, including CANCELLED: a cancelled student may not register again (SR-3, decision 9 Dec). */
    boolean existsByEventIdAndStudentId(UUID eventId, String studentId);

    long countByEventIdAndStatus(UUID eventId, RegistrationStatus status);

    /** SR-4 as changed by CR-1 (ADR-005 decision point 3): main and extra places are counted apart. */
    long countByEventIdAndStatusAndPlace(UUID eventId, RegistrationStatus status, PlaceType place);

    /**
     * SR-12: the number of entries of one event in each state and place type (ADR-005); place is null
     * for Waitlisted entries. A combination without entries has no row.
     */
    @Query("""
            SELECT r.status AS status, r.place AS place, COUNT(r) AS entries
            FROM Registration r
            WHERE r.eventId = :eventId
            GROUP BY r.status, r.place
            """)
    List<EntryCount> countByStatusAndPlace(@Param("eventId") UUID eventId);

    interface EntryCount {
        RegistrationStatus getStatus();

        PlaceType getPlace();

        long getEntries();
    }

    /**
     * SR-6: Waitlisted entries of the same event that are ahead of the given entry, + 1.
     * Order: role-holders first (CR-1, EVR-29), then requested_at, then request_seq (handling order, A9).
     */
    @Query(value = """
            SELECT COUNT(ahead.id) + 1
            FROM registration me
            LEFT JOIN registration ahead
                   ON ahead.event_id = me.event_id
                  AND ahead.status = 'WAITLISTED'
                  AND ((ahead.role_holder AND NOT me.role_holder)
                       OR (ahead.role_holder = me.role_holder
                           AND (ahead.requested_at < me.requested_at
                                OR (ahead.requested_at = me.requested_at AND ahead.request_seq < me.request_seq))))
            WHERE me.id = :registrationId
            """, nativeQuery = true)
    int waitingListPosition(@Param("registrationId") UUID registrationId);

    /**
     * ADR-002 decision point 1, cancel path (SR-8) and attendance path (SR-10): only the event id is read
     * before the event is locked, so the entry itself is loaded after the lock and its state is current.
     */
    @Query("SELECT r.eventId FROM Registration r WHERE r.id = :registrationId")
    Optional<UUID> findEventIdById(@Param("registrationId") UUID registrationId);

    /**
     * SR-8: the first Waitlisted entry of the event, in waiting-list order: role-holders first (CR-1, EVR-29),
     * then requested_at, then request_seq (the same order as SR-6).
     */
    @Query(value = """
            SELECT *
            FROM registration
            WHERE event_id = :eventId
              AND status = 'WAITLISTED'
            ORDER BY role_holder DESC, requested_at, request_seq
            LIMIT 1
            """, nativeQuery = true)
    Optional<Registration> findEarliestWaitlisted(@Param("eventId") UUID eventId);
}
