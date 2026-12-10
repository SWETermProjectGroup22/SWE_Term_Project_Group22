package com.grup22.eventreg.domain;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface RegistrationRepository extends JpaRepository<Registration, UUID> {

    List<Registration> findByEventIdOrderByRequestedAtAsc(UUID eventId);

    /** Any entry, including CANCELLED: a cancelled student may not register again (SR-3, decision 9 Dec). */
    boolean existsByEventIdAndStudentId(UUID eventId, String studentId);

    long countByEventIdAndStatus(UUID eventId, RegistrationStatus status);
}
