package com.grup22.eventreg.domain;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface EventRepository extends JpaRepository<Event, UUID> {

    /**
     * ADR-002 Decision point 1: reads the event with a pessimistic write lock (SELECT ... FOR UPDATE),
     * held until the transaction ends. Requests for the same event are handled one after another,
     * so the count of Registered entries cannot go stale between the check and the insert (SR-4, NFR-1).
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT e FROM Event e WHERE e.id = :id")
    Optional<Event> findByIdForUpdate(@Param("id") UUID id);
}
