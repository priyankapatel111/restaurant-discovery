package com.biteexpress.api.exception;

import com.biteexpress.api.dto.ApiErrorResponse;
import com.mongodb.MongoException;
import com.mongodb.MongoExecutionTimeoutException;
import jakarta.validation.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.BindException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.LinkedHashMap;
import java.util.Map;

@RestControllerAdvice
public class GlobalExceptionHandler {
    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(NotFoundException.class)
    public ResponseEntity<ApiErrorResponse> notFound(NotFoundException ex) {
        return response(HttpStatus.NOT_FOUND, ex.getMessage(), null);
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ApiErrorResponse> noResourceFound(NoResourceFoundException ex) {
        return response(HttpStatus.NOT_FOUND, "Resource not found: " + ex.getResourcePath(), null);
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ApiErrorResponse> methodNotSupported(HttpRequestMethodNotSupportedException ex) {
        return response(HttpStatus.METHOD_NOT_ALLOWED, "HTTP method not supported: " + ex.getMethod(), null);
    }

    @ExceptionHandler({
            IllegalArgumentException.class,
            MethodArgumentNotValidException.class,
            BindException.class,
            HandlerMethodValidationException.class,
            ConstraintViolationException.class,
            MethodArgumentTypeMismatchException.class,
            MissingServletRequestParameterException.class,
            HttpMessageNotReadableException.class
    })
    public ResponseEntity<ApiErrorResponse> badRequest(Exception ex) {
        Map<String, String> fieldErrors = new LinkedHashMap<>();
        String message = switch (ex) {
            case MethodArgumentNotValidException validation -> {
                validation.getBindingResult().getFieldErrors()
                        .forEach(err -> fieldErrors.putIfAbsent(err.getField(), err.getDefaultMessage()));
                yield validation.getBindingResult().getFieldErrors().stream()
                        .map(error -> error.getField() + ": " + error.getDefaultMessage())
                        .reduce((a, b) -> a + "; " + b)
                        .orElse("Validation failed");
            }
            case BindException bind -> {
                bind.getBindingResult().getFieldErrors()
                        .forEach(err -> fieldErrors.putIfAbsent(err.getField(), err.getDefaultMessage()));
                yield bind.getBindingResult().getFieldErrors().stream()
                        .map(error -> error.getField() + ": " + error.getDefaultMessage())
                        .reduce((a, b) -> a + "; " + b)
                        .orElse("Invalid request parameters");
            }
            case HandlerMethodValidationException methodValidation -> {
                methodValidation.getParameterValidationResults().forEach(result -> {
                    String paramName = result.getMethodParameter().getParameterName();
                    String key = paramName != null ? paramName : "parameter";
                    result.getResolvableErrors().forEach(err ->
                            fieldErrors.putIfAbsent(key, err.getDefaultMessage()));
                });
                yield fieldErrors.isEmpty()
                        ? "Validation failed for request parameters"
                        : fieldErrors.entrySet().stream()
                                .map(e -> e.getKey() + ": " + e.getValue())
                                .reduce((a, b) -> a + "; " + b)
                                .orElse("Validation failed for request parameters");
            }
            case ConstraintViolationException violation -> violation.getConstraintViolations().stream()
                    .map(v -> v.getPropertyPath() + ": " + v.getMessage())
                    .reduce((a, b) -> a + "; " + b)
                    .orElse("Constraint violation");
            case MethodArgumentTypeMismatchException mismatch ->
                    "Invalid value for parameter '" + mismatch.getName() + "'";
            case MissingServletRequestParameterException missing ->
                    "Required parameter '" + missing.getParameterName() + "' is missing";
            case HttpMessageNotReadableException ignored -> "Malformed JSON request body";
            default -> ex.getMessage();
        };
        return response(HttpStatus.BAD_REQUEST, message, fieldErrors);
    }

    @ExceptionHandler(MongoExecutionTimeoutException.class)
    public ResponseEntity<ApiErrorResponse> queryTimeout(MongoExecutionTimeoutException ex) {
        log.warn("MongoDB query timed out: {}", ex.getMessage());
        return response(HttpStatus.GATEWAY_TIMEOUT,
                "Database query timed out. Please narrow your search filters and try again.", null);
    }

    @ExceptionHandler({DataAccessException.class, MongoException.class})
    public ResponseEntity<ApiErrorResponse> databaseUnavailable(Exception ex) {
        log.error("Database error occurred", ex);
        return response(HttpStatus.SERVICE_UNAVAILABLE,
                "Database is currently unavailable. Please try again shortly.", null);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiErrorResponse> unexpectedError(Exception ex) {
        log.error("Unhandled exception", ex);
        return response(HttpStatus.INTERNAL_SERVER_ERROR,
                "An unexpected error occurred. Please try again later.", null);
    }

    private ResponseEntity<ApiErrorResponse> response(
            HttpStatus status, String message, Map<String, String> fieldErrors) {
        return ResponseEntity.status(status)
                .body(ApiErrorResponse.of(status.value(), status.getReasonPhrase(), message, fieldErrors));
    }
}
