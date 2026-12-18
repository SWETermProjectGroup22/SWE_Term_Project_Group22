package com.grup22.eventreg.domain;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

/** SR-13 (EVR-38): the state-change records of the entries. */
public interface StateChangeRepository extends JpaRepository<StateChange, UUID> {

    List<StateChange> findByRegistrationId(UUID registrationId);
}
