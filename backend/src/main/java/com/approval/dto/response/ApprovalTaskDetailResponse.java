package com.approval.dto.response;

import com.approval.entity.ApprovalRequest;
import com.approval.entity.ApprovalRequestStatus;
import java.time.Instant;

public record ApprovalTaskDetailResponse(
    Long id,
    Integer stepOrder,
    ApprovalRequestStatus status,
    Instant assignedAt,
    Instant actionAt,
    String comments,
    Long approverId,
    String approverFullName,
    String approverEmail,
    DocumentResponse document
) {
    public static ApprovalTaskDetailResponse from(ApprovalRequest task, DocumentResponse document) {
        return new ApprovalTaskDetailResponse(
            task.getId(),
            task.getStepOrder(),
            task.getStatus(),
            task.getAssignedAt(),
            task.getActionAt(),
            task.getComments(),
            task.getApprover().getId(),
            task.getApprover().getFullName(),
            task.getApprover().getEmail(),
            document
        );
    }
}
