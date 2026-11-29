package com.vetispilot.common;

import org.springframework.http.HttpStatus;

/**
 * A rule said "no". The handler turns it into {"status": 409, "error": "OUT_OF_STOCK", "message": "..."}.
 * The error code is stable (for the panel and for tests); the message is for people.
 */
public class ApiException extends RuntimeException {

    private final HttpStatus status;
    private final String code;

    public ApiException(HttpStatus status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    public HttpStatus getStatus() { return status; }
    public String getCode() { return code; }
}
