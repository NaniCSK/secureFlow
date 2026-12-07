package com.secureflow.notificationservice.event;

// The message itself is wrong (e.g. a known event type without its payload).
// Retrying cannot fix it, so the error handler sends it straight to the DLT.
public class InvalidEventException extends RuntimeException {

    public InvalidEventException(String message) {
        super(message);
    }
}
