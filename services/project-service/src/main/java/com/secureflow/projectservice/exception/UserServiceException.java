package com.secureflow.projectservice.exception;

import org.springframework.http.HttpStatus;

// Raised when a call to User Service fails. status says how the caller should see it:
// NOT_FOUND when the user does not exist, SERVICE_UNAVAILABLE when User Service cannot be reached.
public class UserServiceException extends RuntimeException {

    private final HttpStatus status;

    public UserServiceException(HttpStatus status, String message, Throwable cause) {
        super(message, cause);
        this.status = status;
    }

    public HttpStatus getStatus() {
        return status;
    }
}
