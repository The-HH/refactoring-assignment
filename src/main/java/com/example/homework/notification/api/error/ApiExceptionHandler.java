package com.example.homework.notification.api.error;

import com.example.homework.notification.service.DispatchException;
import com.example.homework.notification.service.ErrorCode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.*;
import org.springframework.jdbc.CannotGetJdbcConnectionException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import java.net.URI;
import java.sql.SQLTransientConnectionException;
import java.util.*;

@Slf4j
@RestControllerAdvice
class ApiExceptionHandler extends ResponseEntityExceptionHandler {
    @ExceptionHandler(DispatchException.class)
    ResponseEntity<Object> dispatchError(DispatchException failure) {
        ProblemDetail body = problem(failure.code());
        if (failure.dispatchId() != null) {
            body.setProperty("dispatchId", failure.dispatchId());
        }
        HttpHeaders headers = new HttpHeaders();
        if (failure.retryAfterSeconds() != null) {
            headers.set(HttpHeaders.RETRY_AFTER, failure.retryAfterSeconds().toString());
        }
        return response(body, headers);
    }

    @Override
    protected ResponseEntity<Object> handleExceptionInternal(
            Exception failure, Object ignored,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        if (status.isSameCodeAs(HttpStatus.UNSUPPORTED_MEDIA_TYPE) && request instanceof ServletWebRequest servlet
                && servlet.getRequest().getContentLengthLong() == 0) {
            status = HttpStatus.BAD_REQUEST;
        }
        ErrorCode error = switch (HttpStatus.resolve(status.value())) {
            case NOT_FOUND -> ErrorCode.NOT_FOUND;
            case METHOD_NOT_ALLOWED -> ErrorCode.METHOD_NOT_ALLOWED;
            case NOT_ACCEPTABLE -> ErrorCode.NOT_ACCEPTABLE;
            case UNSUPPORTED_MEDIA_TYPE -> ErrorCode.UNSUPPORTED_MEDIA_TYPE;
            case SERVICE_UNAVAILABLE -> ErrorCode.SERVICE_UNAVAILABLE;
            case null, default -> status.is4xxClientError() ? ErrorCode.INVALID_REQUEST : ErrorCode.INTERNAL_ERROR;
        };
        ProblemDetail body = problem(error);
        body.setStatus(status.value());
        if (error == ErrorCode.UNSUPPORTED_MEDIA_TYPE) {
            body.setDetail("Send the request as application/json.");
        } else if (failure instanceof MethodArgumentNotValidException invalid) {
            var errors = invalid.getFieldErrors().stream()
                    .map(field -> new Violation(field.getField(), field.getDefaultMessage())).toList();
            body.setProperty("errors", errors);
            errors.stream().findFirst().map(Violation::message).ifPresent(body::setDetail);
        }
        return response(body, headers);
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<Object> unexpected(Exception failure) {
        log.error("Dispatch request failed exceptionTypes={}", exceptionTypes(failure));
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof CannotGetJdbcConnectionException || cause instanceof SQLTransientConnectionException) {
                return response(problem(ErrorCode.SERVICE_UNAVAILABLE), HttpHeaders.EMPTY);
            }
        }
        return response(problem(ErrorCode.INTERNAL_ERROR), HttpHeaders.EMPTY);
    }

    private String exceptionTypes(Throwable failure) {
        Set<Throwable> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        StringJoiner types = new StringJoiner(" <- ");
        for (Throwable cause = failure; cause != null && seen.add(cause); cause = cause.getCause()) {
            types.add(cause.getClass().getName());
        }
        return types.toString();
    }

    private ProblemDetail problem(ErrorCode code) {
        ProblemDetail problem = ProblemDetail.forStatus(code.getStatus());
        problem.setTitle(code.getTitle());
        problem.setType(URI.create("urn:problem:notification:" + code.name().toLowerCase(Locale.ROOT).replace('_', '-')));
        problem.setInstance(URI.create("urn:uuid:" + UUID.randomUUID()));
        problem.setProperty("code", code.name());
        return problem;
    }

    private ResponseEntity<Object> response(ProblemDetail body, HttpHeaders headers) {
        return ResponseEntity.status(body.getStatus()).headers(headers)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON).body(body);
    }

    private record Violation(String field, String message) {
    }
}
