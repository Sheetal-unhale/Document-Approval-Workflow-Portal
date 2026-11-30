package com.approval.dto.response;

import com.approval.entity.Notification;
import com.approval.entity.NotificationType;
import java.time.Instant;

public record NotificationResponse(
    Long id,
    Long documentId,
    Long approvalRequestId,
    NotificationType type,
    String title,
    String message,
    boolean read,
    Instant createdAt
) {
    public static NotificationResponse fromEntity(Notification n) {
        return new NotificationResponse(
            n.getId(),
            n.getDocument().getId(),
            n.getApprovalRequest() != null ? n.getApprovalRequest().getId() : null,
            n.getType(),
            n.getTitle(),
            n.getMessage(),
            n.isRead(),
            n.getCreatedAt()
        );
    }
}
