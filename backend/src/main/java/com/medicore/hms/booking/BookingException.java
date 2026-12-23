package com.medicore.hms.booking;

import org.springframework.http.HttpStatus;

/**
 * An error on the public booking page. It carries a short code as well as the English message,
 * so the page can show the same error in the patient's language.
 */
public class BookingException extends RuntimeException {

    private final HttpStatus status;
    private final String code;

    public BookingException(HttpStatus status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    public HttpStatus status() { return status; }
    public String code() { return code; }
}
