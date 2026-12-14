package com.grup22.eventreg.error;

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
    private static final Set<String> CONFLICT_CODES = Set.of("DUPLICATE_REGISTRATION", "EVENT_FULL", "REGISTRATION_CLOSED");

    @ExceptionHandler(DomainException.class)
    public ResponseEntity<ErrorResponse> handle(DomainException e) {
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

    /** EVR-26 Part B (ADR-002 Decision point 2): skeleton, translation added test-first. */
    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ErrorResponse> handle(DataIntegrityViolationException e) {
        throw e;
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
