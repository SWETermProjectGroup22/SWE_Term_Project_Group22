package com.grup22.eventreg.error;

/** A rejected request. The code is returned to the client (for example "NOT_FOUND"). */
public class DomainException extends RuntimeException {

    private final String code;

    public DomainException(String code, String message) {
        super(message);
        this.code = code;
    }

    public String getCode() {
        return code;
    }
}
