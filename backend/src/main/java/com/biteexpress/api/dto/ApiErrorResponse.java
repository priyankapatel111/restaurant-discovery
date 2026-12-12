package com.biteexpress.api.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.Instant;
import java.util.Map;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record ApiErrorResponse(
        Instant timestamp,
        int status,
        String error,
        String message,
        Map<String, String> fieldErrors
) {
    public ApiErrorResponse {
        fieldErrors = (fieldErrors == null || fieldErrors.isEmpty()) ? null : Map.copyOf(fieldErrors);
    }

    public static ApiErrorResponse of(int status, String error, String message, Map<String, String> fieldErrors) {
        return new ApiErrorResponse(Instant.now(), status, error, message, fieldErrors);
    }
}
