package com.approval.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Size;

@Schema(description = "Approver decision payload (comments optional for approve, required for reject)")
public record ApprovalDecisionRequest(
    @Size(max = 2000, message = "Comments must not exceed 2000 characters")
    String comments
) {
}
