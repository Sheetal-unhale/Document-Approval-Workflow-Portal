package com.approval.dto.response;

import com.approval.entity.ApprovalAction;
import com.approval.entity.ApprovalHistory;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;

@Schema(description = "Audit history event for a document approval workflow")
public record ApprovalHistoryResponse(
    Long id,
    Long documentId,
    Long approvalRequestId,
    Integer stepOrder,
    Long actionById,
    String actionByFullName,
    String actionByEmail,
    ApprovalAction action,
    String comments,
    Instant actionAt
) {
    public static ApprovalHistoryResponse fromEntity(ApprovalHistory history) {
        return new ApprovalHistoryResponse(
            history.getId(),
            history.getDocument().getId(),
            history.getApprovalRequest() != null ? history.getApprovalRequest().getId() : null,
            history.getApprovalRequest() != null ? history.getApprovalRequest().getStepOrder() : null,
            history.getActionBy().getId(),
            history.getActionBy().getFullName(),
            history.getActionBy().getEmail(),
            history.getAction(),
            history.getComments(),
            history.getActionAt()
        );
    }
}
