package com.approval.dto.response;

import com.approval.entity.ApprovalRequest;
import com.approval.entity.ApprovalRequestStatus;
import com.approval.entity.DocumentStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;

@Schema(description = "Approval task / request summary response DTO")
public record ApprovalRequestResponse(
    Long id,
    Long documentId,
    String documentTitle,
    String documentTypeCode,
    String documentTypeName,
    DocumentStatus documentStatus,
    Instant documentSubmittedAt,
    Long submittedById,
    String submittedByFullName,
    String submittedByEmail,
    Long approverId,
    String approverFullName,
    String approverEmail,
    Integer stepOrder,
    ApprovalRequestStatus status,
    Instant assignedAt,
    Instant actionAt,
    String comments
) {
    public static ApprovalRequestResponse fromEntity(ApprovalRequest req) {
        return new ApprovalRequestResponse(
            req.getId(),
            req.getDocument().getId(),
            req.getDocument().getTitle(),
            req.getDocument().getDocumentType().getCode(),
            req.getDocument().getDocumentType().getName(),
            req.getDocument().getStatus(),
            req.getDocument().getSubmittedAt(),
            req.getDocument().getSubmittedBy().getId(),
            req.getDocument().getSubmittedBy().getFullName(),
            req.getDocument().getSubmittedBy().getEmail(),
            req.getApprover().getId(),
            req.getApprover().getFullName(),
            req.getApprover().getEmail(),
            req.getStepOrder(),
            req.getStatus(),
            req.getAssignedAt(),
            req.getActionAt(),
            req.getComments()
        );
    }
}
