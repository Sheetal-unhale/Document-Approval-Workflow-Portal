package com.approval.dto.common;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.Map;

@JsonInclude(JsonInclude.Include.NON_NULL)
@Schema(description = "Consistent API error response payload")
public record ApiErrorResponse(
    @Schema(description = "UTC timestamp when the error occurred", example = "2026-11-30T07:30:00Z")
    Instant timestamp,

    @Schema(description = "HTTP status code", example = "400")
    int status,

    @Schema(description = "Standard HTTP error code identifier", example = "BAD_REQUEST")
    String error,

    @Schema(description = "Human-readable error description", example = "Validation failed for request payload")
    String message,

    @Schema(description = "Request URI path", example = "/api/v1/document-types")
    String path,

    @Schema(description = "Field-level Bean Validation error details when status is 400")
    Map<String, String> fieldErrors
) {
    public static ApiErrorResponse of(int status, String error, String message, String path) {
        return new ApiErrorResponse(Instant.now(), status, error, message, path, null);
    }

    public static ApiErrorResponse ofValidation(
            int status, String error, String message, String path, Map<String, String> fieldErrors) {
        return new ApiErrorResponse(Instant.now(), status, error, message, path, fieldErrors);
    }
}
