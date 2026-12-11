package com.ecommerce.order.exception;

import com.ecommerce.order.dto.ApiError;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientResponseException;

import java.net.SocketTimeoutException;
import java.time.LocalDateTime;

import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.bulkhead.BulkheadFullException;
import io.github.resilience4j.ratelimiter.RequestNotPermitted;

@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(RestClientResponseException.class)
    public ResponseEntity<ApiError> handleDownstreamResponse(
            RestClientResponseException ex) {

        HttpStatus status = switch (ex.getStatusCode().value()) {
            case 404 -> HttpStatus.NOT_FOUND;
            case 409 -> HttpStatus.CONFLICT;
            default -> HttpStatus.BAD_GATEWAY;
        };

        ApiError error = new ApiError(
                LocalDateTime.now(),
                status.value(),
                status.getReasonPhrase(),
                "A dependent service could not complete the request.");

        return ResponseEntity.status(status).body(error);
    }

    @ExceptionHandler(ResourceAccessException.class)
    public ResponseEntity<ApiError> handleServiceConnectionFailure(
            ResourceAccessException ex) {

        boolean timedOut = hasTimeoutCause(ex);

        HttpStatus status = timedOut
                ? HttpStatus.GATEWAY_TIMEOUT
                : HttpStatus.SERVICE_UNAVAILABLE;

        ApiError error = new ApiError(
                LocalDateTime.now(),
                status.value(),
                status.getReasonPhrase(),
                timedOut
                        ? "A dependent service did not respond in time."
                        : "A dependent service is currently unreachable.");

        return ResponseEntity.status(status).body(error);
    }

    private boolean hasTimeoutCause(Throwable ex) {
        Throwable current = ex;

        while (current != null) {
            if (current instanceof SocketTimeoutException) {
                return true;
            }

            current = current.getCause();
        }

        return false;
    }

    @ExceptionHandler(CallNotPermittedException.class)
    public ResponseEntity<ApiError> handleCircuitBreakerOpen(
            CallNotPermittedException ex) {

        ApiError error = new ApiError(
                LocalDateTime.now(),
                HttpStatus.SERVICE_UNAVAILABLE.value(),
                "Service Unavailable",
                "A dependent service is temporarily unavailable.");

        return ResponseEntity
                .status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(error);
    }

    @ExceptionHandler(BulkheadFullException.class)
    public ResponseEntity<ApiError> handleBulkheadFull(
            BulkheadFullException ex) {

        ApiError error = new ApiError(
                LocalDateTime.now(),
                503,
                "Service Unavailable",
                "Too many concurrent requests to a dependent service.");

        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(error);
    }

    @ExceptionHandler(RequestNotPermitted.class)
    public ResponseEntity<ApiError> handleRateLimitExceeded(
            RequestNotPermitted ex) {

        ApiError error = new ApiError(
                LocalDateTime.now(),
                429,
                "Too Many Requests",
                "Product Service request rate limit exceeded.");

        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .body(error);
    }
}