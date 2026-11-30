package com.approval.dto.response;

import com.approval.entity.ApprovalHistory;
import com.approval.entity.ApprovalRequest;
import com.approval.entity.Document;
import com.approval.entity.DocumentStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;

@Schema(description = "Full document representation with sequential approval steps and history")
public record DocumentResponse(
    Long id,
    String title,
    String description,
    String documentTypeCode,
    String documentTypeName,
    Long submittedById,
    String submittedByFullName,
    String submittedByEmail,
    String originalFilename,
    String mimeType,
    Long fileSize,
    DocumentStatus status,
    Instant submittedAt,
    Instant updatedAt,
    List<ApprovalRequestResponse> approvalRequests,
    List<ApprovalHistoryResponse> history
) {
    public static DocumentResponse fromEntity(
            Document doc,
            List<ApprovalRequest> requests,
            List<ApprovalHistory> historyList) {
        return new DocumentResponse(
            doc.getId(),
            doc.getTitle(),
            doc.getDescription(),
            doc.getDocumentType().getCode(),
            doc.getDocumentType().getName(),
            doc.getSubmittedBy().getId(),
            doc.getSubmittedBy().getFullName(),
            doc.getSubmittedBy().getEmail(),
            doc.getOriginalFilename(),
            doc.getMimeType(),
            doc.getFileSize(),
            doc.getStatus(),
            doc.getSubmittedAt(),
            doc.getUpdatedAt(),
            requests.stream().map(ApprovalRequestResponse::fromEntity).toList(),
            historyList.stream().map(ApprovalHistoryResponse::fromEntity).toList()
        );
    }
}
