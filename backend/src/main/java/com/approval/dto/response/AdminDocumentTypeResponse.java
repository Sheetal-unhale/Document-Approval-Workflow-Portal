package com.approval.dto.response;

import com.approval.entity.DocumentType;
import com.approval.entity.RoleName;
import com.approval.entity.WorkflowStep;
import java.time.Instant;
import java.util.List;

public record AdminDocumentTypeResponse(
    Long id,
    String code,
    String name,
    String description,
    boolean active,
    List<String> allowedExtensions,
    boolean workflowComplete,
    List<WorkflowStepResponse> steps,
    Instant createdAt,
    Instant updatedAt
) {
    public static AdminDocumentTypeResponse from(DocumentType docType, List<WorkflowStep> steps) {
        List<WorkflowStepResponse> mappedSteps = steps.stream()
            .map(WorkflowStepResponse::fromEntity)
            .toList();

        boolean complete = steps.size() == 2
            && steps.get(0).getStepOrder() == 1
            && steps.get(1).getStepOrder() == 2
            && steps.get(0).isActive()
            && steps.get(1).isActive()
            && steps.get(0).getApprover().isActive()
            && steps.get(1).getApprover().isActive()
            && steps.get(0).getApprover().hasRole(RoleName.APPROVER)
            && steps.get(1).getApprover().hasRole(RoleName.APPROVER)
            && !steps.get(0).getApprover().getId().equals(steps.get(1).getApprover().getId());

        return new AdminDocumentTypeResponse(
            docType.getId(),
            docType.getCode(),
            docType.getName(),
            docType.getDescription(),
            docType.isActive(),
            docType.getAllowedExtensionList(),
            complete,
            mappedSteps,
            docType.getCreatedAt(),
            docType.getUpdatedAt()
        );
    }
}
