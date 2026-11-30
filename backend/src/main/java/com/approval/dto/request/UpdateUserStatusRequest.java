package com.approval.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;

@Schema(description = "Admin request to activate or deactivate a user account")
public record UpdateUserStatusRequest(
    @NotNull(message = "active flag is required")
    Boolean active
) {
}
