package com.grup22.eventreg.domain;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface RegistrationRepository extends JpaRepository<Registration, UUID> {

    List<Registration> findByEventIdOrderByRequestedAtAsc(UUID eventId);

    /** Any entry, including CANCELLED: a cancelled student may not register again (SR-3, decision 9 Dec). */
    boolean existsByEventIdAndStudentId(UUID eventId, String studentId);

    long countByEventIdAndStatus(UUID eventId, RegistrationStatus status);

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
}
