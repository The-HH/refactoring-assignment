package com.example.homework.notification.api;

import com.example.homework.notification.service.DispatchException;

import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.transaction.TransactionException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice(assignableTypes = LegacyNotificationController.class)
class NotificationErrorHandler {
    private static final Logger log = LoggerFactory.getLogger(NotificationErrorHandler.class);

    @ExceptionHandler(DispatchException.class)
    ResponseEntity<ErrorResponse> dispatchError(DispatchException failure, HttpServletRequest request) {
        HttpStatus status = switch (failure.code()) {
            case INVALID_REQUEST, UNSUPPORTED_TYPE -> HttpStatus.BAD_REQUEST;
            case RECIPIENT_BLOCKED -> HttpStatus.FORBIDDEN;
            case RATE_LIMITED -> HttpStatus.TOO_MANY_REQUESTS;
            case DELIVERY_FAILED -> HttpStatus.BAD_GATEWAY;
            case CIRCUIT_OPEN -> HttpStatus.SERVICE_UNAVAILABLE;
        };
        String message = switch (failure.code()) {
            case UNSUPPORTED_TYPE -> "Notification type is unsupported.";
            case DELIVERY_FAILED -> "Notification delivery failed.";
            case CIRCUIT_OPEN -> "Notification dispatch is unavailable.";
            default -> failure.getMessage();
        };
        return error(status, failure.code().name(), message, request);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<ErrorResponse> invalidBody(HttpServletRequest request) {
        return error(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "Request body must be valid JSON.", request);
    }

    @ExceptionHandler({DataAccessException.class, TransactionException.class})
    ResponseEntity<ErrorResponse> persistenceError(RuntimeException failure, HttpServletRequest request) {
        log.error("Dispatch persistence error category={}", failure.getClass().getSimpleName());
        return error(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR", "Could not process the request.", request);
    }

    private ResponseEntity<ErrorResponse> error(HttpStatus status, String code, String message,
                                                HttpServletRequest request) {
        return ResponseEntity.status(status)
                .body(new ErrorResponse(status.value(), code, message, request.getRequestURI()));
    }

    record ErrorResponse(int status, String code, String message, String path) {
    }
}
