package com.approval.dto.response;

import com.approval.entity.DocumentType;
import com.approval.entity.WorkflowStep;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

@Schema(description = "Workflow configuration for a document type including its two sequential approvers")
public record WorkflowConfigResponse(
    Long documentTypeId,
    String documentTypeCode,
    String documentTypeName,
    boolean active,
    List<WorkflowStepResponse> steps
) {
    public static WorkflowConfigResponse from(DocumentType docType, List<WorkflowStep> steps) {
        List<WorkflowStepResponse> mappedSteps = steps.stream()
            .map(WorkflowStepResponse::fromEntity)
            .toList();
        return new WorkflowConfigResponse(
            docType.getId(),
            docType.getCode(),
            docType.getName(),
            docType.isActive(),
            mappedSteps
        );
    }
}
