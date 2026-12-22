package com.grup22.eventreg.error;

import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;

import java.sql.SQLException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * EVR-26 Part B / SR-3, ADR-002 Decision point 2: if the unique constraint on (event_id, student_id)
 * is violated anyway (the service check and the event lock normally stop a repeated request first),
 * the caller gets the same answer as for the service check: 409 DUPLICATE_REGISTRATION (SR-14 body).
 * Any other integrity violation is not turned into a duplicate answer.
 */
class DuplicateConstraintTranslationTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    @Test
    void violationOfTheEventStudentConstraintIsADuplicateRegistration() {
        DataIntegrityViolationException violation = violationOf("uq_registration_event_student");

        ResponseEntity<GlobalExceptionHandler.ErrorResponse> response = handler.handle(violation, new MockHttpServletRequest());

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().code()).isEqualTo("DUPLICATE_REGISTRATION");
    }

    @Test
    void violationOfAnotherConstraintIsNotReportedAsADuplicate() {
        DataIntegrityViolationException violation = violationOf("registration_event_id_fkey");

        assertThatThrownBy(() -> handler.handle(violation, new MockHttpServletRequest())).isSameAs(violation);
    }

    private static DataIntegrityViolationException violationOf(String constraintName) {
        return new DataIntegrityViolationException("could not execute statement",
                new ConstraintViolationException("duplicate key value", new SQLException("23505"), constraintName));
    }
}
