package com.secureflow.apigateway.exception;

import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.time.Instant;

@RestControllerAdvice
public class GatewayExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GatewayExceptionHandler.class);

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiErrorResponse> handleException(Exception exception, HttpServletRequest request) {
        if (exception instanceof ErrorResponse errorResponse) {
            // 404, 405, 415 and friends keep their own status instead of becoming a 500.
            HttpStatusCode status = errorResponse.getStatusCode();
            HttpStatus resolved = HttpStatus.resolve(status.value());
            String reason = resolved != null ? resolved.getReasonPhrase() : "Error";
            log.debug("{} {} -> {}: {}", request.getMethod(), request.getRequestURI(), status.value(), exception.getMessage());
            return body(status, reason, reason, request);
        }
        // The client gets a generic message; the details (with the correlation ID from the MDC) go to the log.
        log.error("Unhandled error on {} {}", request.getMethod(), request.getRequestURI(), exception);
        return body(HttpStatus.INTERNAL_SERVER_ERROR, "Internal Server Error", "An unexpected error occurred", request);
    }

    private static ResponseEntity<ApiErrorResponse> body(HttpStatusCode status, String error, String message,
                                                         HttpServletRequest request) {
        return ResponseEntity.status(status)
                .body(new ApiErrorResponse(Instant.now(), status.value(), error, message, request.getRequestURI()));
    }
}
