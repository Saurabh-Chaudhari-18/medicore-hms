package com.medicore.hms.common;

/** A request that breaks a business rule; the message is shown to the user as is. */
public class BadRequestException extends RuntimeException {

    public BadRequestException(String message) {
        super(message);
    }
}
