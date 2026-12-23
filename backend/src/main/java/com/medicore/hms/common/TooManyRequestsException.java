package com.medicore.hms.common;

/** Too many attempts from one place in a short time; the caller should wait and try again. */
public class TooManyRequestsException extends RuntimeException {

    public TooManyRequestsException(String message) {
        super(message);
    }
}
