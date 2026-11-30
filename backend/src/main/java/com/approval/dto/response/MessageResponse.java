package com.approval.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Simple status message response")
public record MessageResponse(
    String message
) {
}
