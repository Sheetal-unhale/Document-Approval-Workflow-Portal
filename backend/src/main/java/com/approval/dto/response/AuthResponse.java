package com.approval.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Authentication response containing JWT metadata and safe user profile")
public record AuthResponse(
    @Schema(description = "Signed JWT access token")
    String accessToken,

    @Schema(description = "Authorization token scheme", example = "Bearer")
    String tokenType,

    @Schema(description = "Token validity duration in milliseconds", example = "86400000")
    long expiresInMs,

    @Schema(description = "Authenticated user profile")
    UserSummaryResponse user
) {
    public static AuthResponse of(String accessToken, long expiresInMs, UserSummaryResponse user) {
        return new AuthResponse(accessToken, "Bearer", expiresInMs, user);
    }
}
