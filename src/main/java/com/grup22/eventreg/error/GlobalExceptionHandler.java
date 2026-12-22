package com.grup22.eventreg.error;

import jakarta.servlet.http.HttpServletRequest;
import org.hibernate.exception.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.util.Set;
import java.util.stream.Collectors;

/**
 * SR-14 error contract (EVR-11): every error body is {"code", "message"}.
 * Invalid input -> 400, caller not allowed (SR-7, EVR-21) -> 403, unknown resource -> 404,
 * conflict with the current state -> 409.
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    public record ErrorResponse(String code, String message) {
    }

    /** Domain codes for requests that are valid in form but conflict with the stored state. */
    private static final Set<String> CONFLICT_CODES = Set.of("DUPLICATE_REGISTRATION", "EVENT_FULL", "REGISTRATION_CLOSED",
            "INVALID_STATE_TRANSITION", "CANCELLATION_CLOSED", "ATTENDANCE_CLOSED",
            "NO_EXTRA_CAPACITY", "EXTRA_PLACES_ALREADY_OPEN");

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    /**
     * EVR-53 (AC1): a rejected request leaves one line with method, path and error code, so a
     * problem on a deploy can be traced. INFO, not WARN: a rejection by a business rule is expected
     * behaviour. The path holds the event or registration id; the request body, the query string
     * and the headers (Authorization) are not logged.
     */
    @ExceptionHandler(DomainException.class)
    public ResponseEntity<ErrorResponse> handle(DomainException e, HttpServletRequest request) {
        logRejected(request, e.getCode());
        HttpStatus status;
        if ("NOT_FOUND".equals(e.getCode())) {
            status = HttpStatus.NOT_FOUND;
        } else if ("FORBIDDEN".equals(e.getCode())) {
            status = HttpStatus.FORBIDDEN;
        } else if (CONFLICT_CODES.contains(e.getCode())) {
            status = HttpStatus.CONFLICT;
        } else {
            status = HttpStatus.BAD_REQUEST;
        }
        return error(status, e.getCode(), e.getMessage());
    }

    private static void logRejected(HttpServletRequest request, String code) {
        log.info("rejected {} {} code={}", request.getMethod(), request.getRequestURI(), code);
    }

    /** Unique constraint of V3 on (event_id, student_id): one entry per student and event (SR-3, A5). */
    static final String EVENT_STUDENT_CONSTRAINT = "uq_registration_event_student";

    /**
     * EVR-26 Part B (ADR-002 Decision point 2): if the unique constraint is violated anyway, the caller
     * gets the same answer as for the service check (SR-3). Other integrity violations are not duplicates
     * and are rethrown.
     */
    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ErrorResponse> handle(DataIntegrityViolationException e, HttpServletRequest request) {
        if (violatedConstraint(e).equalsIgnoreCase(EVENT_STUDENT_CONSTRAINT)) {
            logRejected(request, "DUPLICATE_REGISTRATION");
            return error(HttpStatus.CONFLICT, "DUPLICATE_REGISTRATION",
                    "Student already has an entry for this event");
        }
        throw e;
    }

    private static String violatedConstraint(Throwable e) {
        for (Throwable cause = e; cause != null; cause = cause.getCause()) {
            if (cause instanceof ConstraintViolationException violation && violation.getConstraintName() != null) {
                return violation.getConstraintName();
            }
        }
        return "";
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ErrorResponse> handle(MethodArgumentNotValidException e) {
        String message = e.getBindingResult().getFieldErrors().stream()
                .map(error -> error.getField() + " " + error.getDefaultMessage())
                .sorted()
                .collect(Collectors.joining("; "));
        return error(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", message);
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ErrorResponse> handle(MethodArgumentTypeMismatchException e) {
        // Only the parameter is named: the value sent by the caller is not echoed.
        return error(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR",
                "Invalid value for " + e.getName());
    }

    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<ErrorResponse> handle(MissingServletRequestParameterException e) {
        return error(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR",
                "Missing parameter " + e.getParameterName());
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ErrorResponse> handle(HttpMessageNotReadableException e) {
        // The parser's detail is not returned: it can echo parts of the request body.
        return error(HttpStatus.BAD_REQUEST, "MALFORMED_REQUEST", "Request body is not valid JSON");
    }

    private static ResponseEntity<ErrorResponse> error(HttpStatus status, String code, String message) {
        return ResponseEntity.status(status).body(new ErrorResponse(code, message));
    }
}
