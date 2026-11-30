package com.approval.dto.response;

import com.approval.entity.WorkflowStep;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Configured sequential approval step for a document type")
public record WorkflowStepResponse(
    Long id,
    Integer stepOrder,
    Long approverId,
    String approverFullName,
    String approverEmail,
    boolean active
) {
    public static WorkflowStepResponse fromEntity(WorkflowStep step) {
        return new WorkflowStepResponse(
            step.getId(),
            step.getStepOrder(),
            step.getApprover().getId(),
            step.getApprover().getFullName(),
            step.getApprover().getEmail(),
            step.isActive()
        );
    }
}
