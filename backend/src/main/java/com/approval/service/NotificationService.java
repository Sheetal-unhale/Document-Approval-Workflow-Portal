package com.approval.service;

import com.approval.dto.response.NotificationFeedResponse;
import com.approval.dto.response.NotificationResponse;
import com.approval.entity.ApprovalRequest;
import com.approval.entity.Document;
import com.approval.entity.Notification;
import com.approval.entity.NotificationType;
import com.approval.entity.User;
import com.approval.exception.ForbiddenOperationException;
import com.approval.exception.ResourceNotFoundException;
import com.approval.repository.NotificationRepository;
import com.approval.security.CurrentUserService;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class NotificationService {

    private final NotificationRepository notificationRepo;
    private final CurrentUserService currentUserService;

    public NotificationService(
            NotificationRepository notificationRepo,
            CurrentUserService currentUserService) {
        this.notificationRepo = notificationRepo;
        this.currentUserService = currentUserService;
    }

    @Transactional
    public void notifyTaskAssigned(User approver, Document doc, ApprovalRequest task) {
        Notification n = new Notification();
        n.setRecipient(approver);
        n.setDocument(doc);
        n.setApprovalRequest(task);
        n.setType(NotificationType.TASK_ASSIGNED);
        n.setTitle("Approval Task Assigned (Level " + task.getStepOrder() + ")");
        n.setMessage(
            "Document \"" + doc.getTitle() + "\" (" + doc.getDocumentType().getName()
                + ") requires your Level " + task.getStepOrder() + " review."
        );
        n.setRead(false);
        notificationRepo.saveAndFlush(n);
    }

    @Transactional
    public void notifyDocumentApproved(Document doc) {
        Notification n = new Notification();
        n.setRecipient(doc.getSubmittedBy());
        n.setDocument(doc);
        n.setApprovalRequest(null);
        n.setType(NotificationType.DOCUMENT_APPROVED);
        n.setTitle("Document Approved");
        n.setMessage(
            "Your " + doc.getDocumentType().getName() + " \"" + doc.getTitle()
                + "\" has completed all approval levels and is now APPROVED."
        );
        n.setRead(false);
        notificationRepo.saveAndFlush(n);
    }

    @Transactional
    public void notifyDocumentRejected(Document doc, ApprovalRequest rejectedTask, String reason) {
        Notification n = new Notification();
        n.setRecipient(doc.getSubmittedBy());
        n.setDocument(doc);
        n.setApprovalRequest(rejectedTask);
        n.setType(NotificationType.DOCUMENT_REJECTED);
        n.setTitle("Document Rejected at Level " + rejectedTask.getStepOrder());
        n.setMessage(
            "Your " + doc.getDocumentType().getName() + " \"" + doc.getTitle()
                + "\" was rejected at Level " + rejectedTask.getStepOrder() + ": " + reason
        );
        n.setRead(false);
        notificationRepo.saveAndFlush(n);
    }

    @Transactional(readOnly = true)
    public NotificationFeedResponse getMyNotifications() {
        User caller = currentUserService.requireActiveCurrentUser();
        long unreadCount = notificationRepo.countByRecipientIdAndReadFalse(caller.getId());
        List<NotificationResponse> items = notificationRepo
            .findTop30ByRecipientIdOrderByCreatedAtDesc(caller.getId())
            .stream()
            .map(NotificationResponse::fromEntity)
            .toList();
        return new NotificationFeedResponse(unreadCount, items);
    }

    @Transactional
    public NotificationResponse markNotificationRead(Long notificationId) {
        User caller = currentUserService.requireActiveCurrentUser();
        Notification notification = notificationRepo.findById(notificationId)
            .orElseThrow(() -> new ResourceNotFoundException("Notification not found"));

        if (!notification.getRecipient().getId().equals(caller.getId())) {
            throw new ForbiddenOperationException("You are not authorized to access this notification");
        }

        notification.setRead(true);
        return NotificationResponse.fromEntity(notificationRepo.saveAndFlush(notification));
    }

    @Transactional
    public NotificationFeedResponse markAllMyNotificationsRead() {
        User caller = currentUserService.requireActiveCurrentUser();
        notificationRepo.markAllReadForRecipient(caller.getId());
        return getMyNotifications();
    }
}
