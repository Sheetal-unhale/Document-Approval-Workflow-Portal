package com.approval.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;

@Schema(description = "Login request payload")
public record LoginRequest(
    @NotBlank(message = "Email is required")
    @Email(message = "Must be a valid email address")
    @Schema(description = "Registered email address", example = "jane.submitter@approval.local")
    String email,

    @NotBlank(message = "Password is required")
    @Schema(description = "Account password", example = "Submitter123!")
    String password
) {
}
