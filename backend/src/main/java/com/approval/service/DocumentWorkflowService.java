package com.approval.service;

import com.approval.dto.common.PagedResponse;
import com.approval.dto.request.ApprovalDecisionRequest;
import com.approval.dto.request.DocumentCreateRequest;
import com.approval.dto.response.ApprovalHistoryResponse;
import com.approval.dto.response.ApprovalRequestResponse;
import com.approval.dto.response.ApprovalTaskDetailResponse;
import com.approval.dto.response.ApproverDashboardResponse;
import com.approval.dto.response.DocumentResponse;
import com.approval.dto.response.SubmitterDashboardResponse;
import com.approval.entity.ApprovalAction;
import com.approval.entity.ApprovalHistory;
import com.approval.entity.ApprovalRequest;
import com.approval.entity.ApprovalRequestStatus;
import com.approval.entity.Document;
import com.approval.entity.DocumentStatus;
import com.approval.entity.DocumentType;
import com.approval.entity.RoleName;
import com.approval.entity.User;
import com.approval.entity.WorkflowStep;
import com.approval.exception.BadRequestException;
import com.approval.exception.ConflictException;
import com.approval.exception.ForbiddenOperationException;
import com.approval.exception.ResourceNotFoundException;
import com.approval.repository.ApprovalHistoryRepository;
import com.approval.repository.ApprovalRequestRepository;
import com.approval.repository.DocumentRepository;
import com.approval.repository.DocumentTypeRepository;
import com.approval.repository.WorkflowStepRepository;
import com.approval.security.CurrentUserService;
import com.approval.service.FileStorageService.StoredFileResult;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.core.io.Resource;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

@Service
public class DocumentWorkflowService {

    public record DownloadAttachmentPayload(
        Resource resource,
        String originalFilename,
        String mimeType,
        long fileSize
    ) {
    }

    private final DocumentRepository docRepo;
    private final DocumentTypeRepository docTypeRepo;
    private final WorkflowStepRepository stepRepo;
    private final ApprovalRequestRepository reqRepo;
    private final ApprovalHistoryRepository historyRepo;
    private final CurrentUserService currentUserService;
    private final FileStorageService fileStorageService;
    private final NotificationService notificationService;

    public DocumentWorkflowService(
            DocumentRepository docRepo,
            DocumentTypeRepository docTypeRepo,
            WorkflowStepRepository stepRepo,
            ApprovalRequestRepository reqRepo,
            ApprovalHistoryRepository historyRepo,
            CurrentUserService currentUserService,
            FileStorageService fileStorageService,
            NotificationService notificationService) {
        this.docRepo = docRepo;
        this.docTypeRepo = docTypeRepo;
        this.stepRepo = stepRepo;
        this.reqRepo = reqRepo;
        this.historyRepo = historyRepo;
        this.currentUserService = currentUserService;
        this.fileStorageService = fileStorageService;
        this.notificationService = notificationService;
    }

    @Transactional
    public DocumentResponse submitMultipartDocument(
            String title,
            String documentTypeCode,
            String description,
            MultipartFile file) {
        User caller = requireSubmitterCaller();
        validateSubmissionTextFields(title, documentTypeCode, description);

        DocumentType docType = resolveActiveDocumentType(documentTypeCode);
        List<User> approvers = resolveValidatedTwoStepApprovers(docType);

        StoredFileResult storedFile = fileStorageService.validateAndStore(file, docType.getAllowedExtensionList());
        registerRollbackFileCleanup(storedFile.storedFilename());

        try {
            return persistSubmittedDocument(
                caller,
                docType,
                approvers.get(0),
                approvers.get(1),
                title.trim(),
                description,
                storedFile.originalFilename(),
                storedFile.storedFilename(),
                storedFile.relativeStoragePath(),
                storedFile.verifiedMimeType(),
                storedFile.fileSize()
            );
        } catch (RuntimeException ex) {
            fileStorageService.deleteQuietly(storedFile.storedFilename());
            throw ex;
        }
    }

    @Transactional
    public DocumentResponse resubmitRejectedDocument(
            Long documentId,
            String title,
            String documentTypeCode,
            String description,
            MultipartFile file) {
        User caller = requireSubmitterCaller();
        validateSubmissionTextFields(title, documentTypeCode, description);

        Document doc = docRepo.findByIdForUpdate(documentId)
            .orElseThrow(() -> new ResourceNotFoundException("Document not found"));
        List<ApprovalRequest> steps = reqRepo.findByDocumentIdForUpdate(doc.getId());

        if (!doc.getSubmittedBy().getId().equals(caller.getId())) {
            throw new ForbiddenOperationException("You are not authorized to edit this document");
        }
        if (doc.getStatus() != DocumentStatus.REJECTED) {
            throw new ConflictException("Only rejected documents can be edited and resubmitted");
        }

        DocumentType docType = resolveActiveDocumentType(documentTypeCode);
        List<User> approvers = resolveValidatedTwoStepApprovers(docType);

        String previousStoredFilename = null;
        if (file != null && !file.isEmpty()) {
            StoredFileResult storedFile = fileStorageService.validateAndStore(file, docType.getAllowedExtensionList());
            registerRollbackFileCleanup(storedFile.storedFilename());
            previousStoredFilename = doc.getStoredFilename();
            doc.setOriginalFilename(storedFile.originalFilename());
            doc.setStoredFilename(storedFile.storedFilename());
            doc.setStoragePath(storedFile.relativeStoragePath());
            doc.setMimeType(storedFile.verifiedMimeType());
            doc.setFileSize(storedFile.fileSize());
        } else {
            String existingExt = fileStorageService.extractNormalizedExtension(doc.getOriginalFilename());
            if (!docType.getAllowedExtensionList().contains(existingExt)) {
                throw new BadRequestException(
                    "Existing attachment '." + existingExt + "' is not allowed for document type "
                        + docType.getCode() + ". Please upload a compatible file."
                );
            }
        }

        doc.setTitle(title.trim());
        doc.setDescription(description != null ? description.trim() : null);
        doc.setDocumentType(docType);
        doc.setStatus(DocumentStatus.PENDING);
        doc = docRepo.saveAndFlush(doc);

        Instant now = Instant.now();
        ApprovalRequest step1 = findOrInitStep(steps, doc, 1);
        step1.setApprover(approvers.get(0));
        step1.setStatus(ApprovalRequestStatus.PENDING);
        step1.setAssignedAt(now);
        step1.setActionAt(null);
        step1.setComments(null);
        reqRepo.saveAndFlush(step1);

        ApprovalRequest step2 = findOrInitStep(steps, doc, 2);
        step2.setApprover(approvers.get(1));
        step2.setStatus(ApprovalRequestStatus.WAITING);
        step2.setAssignedAt(null);
        step2.setActionAt(null);
        step2.setComments(null);
        reqRepo.saveAndFlush(step2);

        recordHistory(doc, null, caller, ApprovalAction.RESUBMITTED, "Document edited and resubmitted for approval");
        notificationService.notifyTaskAssigned(approvers.get(0), doc, step1);

        if (previousStoredFilename != null) {
            registerAfterCommitFileDeletion(previousStoredFilename);
        }

        return toDocumentResponse(doc);
    }

    private ApprovalRequest findOrInitStep(List<ApprovalRequest> steps, Document doc, int stepOrder) {
        return steps.stream()
            .filter(s -> s.getStepOrder() == stepOrder)
            .findFirst()
            .orElseGet(() -> {
                ApprovalRequest req = new ApprovalRequest();
                req.setDocument(doc);
                req.setStepOrder(stepOrder);
                return req;
            });
    }

    private void registerAfterCommitFileDeletion(String oldStoredFilename) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    fileStorageService.deleteQuietly(oldStoredFilename);
                }
            });
        }
    }

    @Transactional
    public DocumentResponse submitDocument(DocumentCreateRequest req) {
        User caller = requireSubmitterCaller();
        DocumentType docType = resolveActiveDocumentType(req.documentTypeCode());
        List<User> approvers = resolveValidatedTwoStepApprovers(docType);

        String origName = StringUtils.hasText(req.originalFilename()) ? req.originalFilename().trim() : "document.pdf";
        String storedName = UUID.randomUUID() + ".pdf";
        String mimeType = StringUtils.hasText(req.mimeType()) ? req.mimeType().trim() : FileStorageService.MIME_PDF;
        long size = req.fileSize() != null ? req.fileSize() : 1024L;

        return persistSubmittedDocument(
            caller,
            docType,
            approvers.get(0),
            approvers.get(1),
            req.title().trim(),
            req.description(),
            origName,
            storedName,
            storedName,
            mimeType,
            size
        );
    }

    @Transactional(readOnly = true)
    public SubmitterDashboardResponse getSubmitterDashboard() {
        User caller = requireSubmitterCaller();
        Long submitterId = caller.getId();

        long total = docRepo.countBySubmittedById(submitterId);
        long pending = docRepo.countBySubmittedByIdAndStatusIn(
            submitterId, List.of(DocumentStatus.PENDING, DocumentStatus.IN_REVIEW));
        long approved = docRepo.countBySubmittedByIdAndStatus(submitterId, DocumentStatus.APPROVED);
        long rejected = docRepo.countBySubmittedByIdAndStatus(submitterId, DocumentStatus.REJECTED);

        List<DocumentResponse> recent = docRepo.findTop5BySubmittedByIdOrderBySubmittedAtDesc(submitterId)
            .stream()
            .map(this::toDocumentResponse)
            .toList();

        return new SubmitterDashboardResponse(total, pending, approved, rejected, recent);
    }

    @Transactional(readOnly = true)
    public PagedResponse<DocumentResponse> listMyDocuments(int page, int size) {
        User caller = requireSubmitterCaller();
        Page<Document> docs = docRepo.findBySubmittedByIdOrderBySubmittedAtDesc(
            caller.getId(), PageRequest.of(page, size));
        return PagedResponse.from(docs, this::toDocumentResponse);
    }

    @Transactional(readOnly = true)
    public PagedResponse<DocumentResponse> listAllDocumentsForAdmin(int page, int size) {
        User caller = currentUserService.requireActiveCurrentUser();
        if (!caller.hasRole(RoleName.ADMIN)) {
            throw new ForbiddenOperationException("Only ADMIN accounts can view all documents");
        }
        Page<Document> docs = docRepo.findAllByOrderBySubmittedAtDesc(PageRequest.of(page, size));
        return PagedResponse.from(docs, this::toDocumentResponse);
    }

    @Transactional(readOnly = true)
    public DocumentResponse getDocumentById(Long documentId) {
        Document doc = loadAuthorizedDocumentEntity(documentId);
        return toDocumentResponse(doc);
    }

    @Transactional(readOnly = true)
    public List<ApprovalHistoryResponse> getDocumentHistory(Long documentId) {
        Document doc = loadAuthorizedDocumentEntity(documentId);
        return historyRepo.findByDocumentIdOrderByActionAtAsc(doc.getId()).stream()
            .map(ApprovalHistoryResponse::fromEntity)
            .toList();
    }

    @Transactional(readOnly = true)
    public DownloadAttachmentPayload downloadDocumentAttachment(Long documentId) {
        Document doc = loadAuthorizedDocumentEntity(documentId);
        Resource resource = fileStorageService.loadAsResource(doc.getStoredFilename());
        return new DownloadAttachmentPayload(
            resource,
            doc.getOriginalFilename(),
            doc.getMimeType(),
            doc.getFileSize()
        );
    }

    private static final List<ApprovalRequestStatus> VISIBLE_APPROVER_STATUSES = List.of(
        ApprovalRequestStatus.PENDING,
        ApprovalRequestStatus.APPROVED,
        ApprovalRequestStatus.REJECTED
    );

    private static final List<ApprovalRequestStatus> COMPLETED_APPROVER_STATUSES = List.of(
        ApprovalRequestStatus.APPROVED,
        ApprovalRequestStatus.REJECTED
    );

    @Transactional(readOnly = true)
    public ApproverDashboardResponse getApproverDashboard() {
        User caller = requireApproverCaller();
        Long approverId = caller.getId();
        long pending = reqRepo.countByApproverIdAndStatus(approverId, ApprovalRequestStatus.PENDING);
        long approved = reqRepo.countByApproverIdAndStatus(approverId, ApprovalRequestStatus.APPROVED);
        long rejected = reqRepo.countByApproverIdAndStatus(approverId, ApprovalRequestStatus.REJECTED);
        return new ApproverDashboardResponse(pending, approved, rejected);
    }

    @Transactional(readOnly = true)
    public PagedResponse<ApprovalRequestResponse> listMyPendingApprovals(int page, int size) {
        User caller = requireApproverCaller();
        Page<ApprovalRequest> tasks = reqRepo.findByApproverIdAndStatusOrderByAssignedAtDesc(
            caller.getId(), ApprovalRequestStatus.PENDING, PageRequest.of(page, size));
        return PagedResponse.from(tasks, ApprovalRequestResponse::fromEntity);
    }

    @Transactional(readOnly = true)
    public PagedResponse<ApprovalRequestResponse> listMyApprovalHistory(int page, int size) {
        User caller = requireApproverCaller();
        Page<ApprovalRequest> tasks = reqRepo.findByApproverIdAndStatusInOrderByActionAtDesc(
            caller.getId(), COMPLETED_APPROVER_STATUSES, PageRequest.of(page, size));
        return PagedResponse.from(tasks, ApprovalRequestResponse::fromEntity);
    }

    @Transactional(readOnly = true)
    public ApprovalTaskDetailResponse getAuthorizedApprovalTaskDetail(Long taskId) {
        User caller = requireApproverCaller();
        ApprovalRequest task = reqRepo.findById(taskId)
            .orElseThrow(() -> new ResourceNotFoundException("Approval task not found"));

        if (!task.getApprover().getId().equals(caller.getId())
                || !VISIBLE_APPROVER_STATUSES.contains(task.getStatus())) {
            throw new ForbiddenOperationException("You are not authorized to access this approval task");
        }

        DocumentResponse docDto = toDocumentResponse(task.getDocument());
        return ApprovalTaskDetailResponse.from(task, docDto);
    }

    @Transactional(readOnly = true)
    public PagedResponse<ApprovalRequestResponse> listMyAssignedTasks(
            ApprovalRequestStatus statusFilter, int page, int size) {
        User caller = requireApproverCaller();

        PageRequest pageReq = PageRequest.of(page, size);
        Page<ApprovalRequest> tasks;
        if (statusFilter != null) {
            if (!VISIBLE_APPROVER_STATUSES.contains(statusFilter)) {
                tasks = Page.empty(pageReq);
            } else {
                tasks = reqRepo.findByApproverIdAndStatusOrderByAssignedAtDesc(
                    caller.getId(), statusFilter, pageReq);
            }
        } else {
            tasks = reqRepo.findByApproverIdAndStatusInOrderByActionAtDesc(
                caller.getId(), VISIBLE_APPROVER_STATUSES, pageReq);
        }

        return PagedResponse.from(tasks, ApprovalRequestResponse::fromEntity);
    }

    @Transactional(readOnly = true)
    public ApprovalRequestResponse getAssignedTaskById(Long taskId) {
        User caller = requireApproverCaller();
        ApprovalRequest task = reqRepo.findById(taskId)
            .orElseThrow(() -> new ResourceNotFoundException("Approval task not found"));

        if (!task.getApprover().getId().equals(caller.getId())
                || !VISIBLE_APPROVER_STATUSES.contains(task.getStatus())) {
            throw new ForbiddenOperationException("You are not authorized to view this approval task");
        }

        return ApprovalRequestResponse.fromEntity(task);
    }

    @Transactional
    public DocumentResponse approveTask(Long taskId, ApprovalDecisionRequest decision) {
        // 1. Identify authenticated user from SecurityContext
        User caller = currentUserService.requireActiveCurrentUser();

        // 2. Load approval request and parent document with pessimistic write locks
        ApprovalRequest task = reqRepo.findByIdForUpdate(taskId)
            .orElseThrow(() -> new ResourceNotFoundException("Approval task not found"));
        Document doc = docRepo.findByIdForUpdate(task.getDocument().getId())
            .orElseThrow(() -> new ResourceNotFoundException("Document not found"));
        List<ApprovalRequest> allSteps = reqRepo.findByDocumentIdForUpdate(doc.getId());

        // 3. Verify task belongs to authenticated user
        verifyAssignedApproverPermission(caller, task);

        // 4. Verify document has not already been rejected or approved
        if (doc.getStatus() == DocumentStatus.APPROVED || doc.getStatus() == DocumentStatus.REJECTED) {
            throw new ConflictException("Document workflow is already finalized with status: " + doc.getStatus());
        }

        // 5. Verify task status is PENDING
        if (task.getStatus() != ApprovalRequestStatus.PENDING) {
            throw new ConflictException("Approval task is not actionable (current status: " + task.getStatus() + ")");
        }

        // 6. Verify previous step is APPROVED when step_order is 2
        if (task.getStepOrder() == 2) {
            ApprovalRequest step1 = allSteps.stream()
                .filter(s -> s.getStepOrder() == 1)
                .findFirst()
                .orElseThrow(() -> new ConflictException("Level 1 approval step is missing"));
            if (step1.getStatus() != ApprovalRequestStatus.APPROVED) {
                throw new ConflictException("Cannot approve Level 2 before Level 1 is APPROVED");
            }
        }

        // 7 & 8. Apply action transactionally and write approval_history
        Instant now = Instant.now();
        String comments = (decision != null && StringUtils.hasText(decision.comments()))
            ? decision.comments().trim()
            : null;

        task.setStatus(ApprovalRequestStatus.APPROVED);
        task.setActionAt(now);
        task.setComments(comments);
        reqRepo.saveAndFlush(task);

        recordHistory(doc, task, caller, ApprovalAction.APPROVED, comments);

        if (task.getStepOrder() == 1) {
            ApprovalRequest step2 = allSteps.stream()
                .filter(s -> s.getStepOrder() == 2)
                .findFirst()
                .orElseThrow(() -> new ConflictException("Level 2 approval step is missing"));
            if (step2.getStatus() != ApprovalRequestStatus.WAITING) {
                throw new ConflictException("Level 2 task is in unexpected state: " + step2.getStatus());
            }
            step2.setStatus(ApprovalRequestStatus.PENDING);
            step2.setAssignedAt(now);
            reqRepo.saveAndFlush(step2);
            doc.setStatus(DocumentStatus.IN_REVIEW);
            Document savedDoc = docRepo.saveAndFlush(doc);
            notificationService.notifyTaskAssigned(step2.getApprover(), savedDoc, step2);
            return toDocumentResponse(savedDoc);
        } else if (task.getStepOrder() == 2) {
            doc.setStatus(DocumentStatus.APPROVED);
            Document savedDoc = docRepo.saveAndFlush(doc);
            notificationService.notifyDocumentApproved(savedDoc);
            return toDocumentResponse(savedDoc);
        } else {
            throw new ConflictException("Unsupported workflow step order: " + task.getStepOrder());
        }
    }

    @Transactional
    public DocumentResponse rejectTask(Long taskId, ApprovalDecisionRequest decision) {
        // 1. Identify authenticated user from SecurityContext
        User caller = currentUserService.requireActiveCurrentUser();

        // 2. Load approval request and parent document with pessimistic write locks
        ApprovalRequest task = reqRepo.findByIdForUpdate(taskId)
            .orElseThrow(() -> new ResourceNotFoundException("Approval task not found"));
        Document doc = docRepo.findByIdForUpdate(task.getDocument().getId())
            .orElseThrow(() -> new ResourceNotFoundException("Document not found"));
        List<ApprovalRequest> allSteps = reqRepo.findByDocumentIdForUpdate(doc.getId());

        // 3. Verify task belongs to authenticated user
        verifyAssignedApproverPermission(caller, task);

        // Mandatory non-empty rejection comment check
        if (decision == null || !StringUtils.hasText(decision.comments())) {
            throw new BadRequestException("A rejection comment is required when rejecting a document");
        }

        // 4. Verify document has not already been rejected or approved
        if (doc.getStatus() == DocumentStatus.APPROVED || doc.getStatus() == DocumentStatus.REJECTED) {
            throw new ConflictException("Document workflow is already finalized with status: " + doc.getStatus());
        }

        // 5. Verify task status is PENDING
        if (task.getStatus() != ApprovalRequestStatus.PENDING) {
            throw new ConflictException("Approval task is not actionable (current status: " + task.getStatus() + ")");
        }

        // 6. Verify previous step is APPROVED when step_order is 2
        if (task.getStepOrder() == 2) {
            ApprovalRequest step1 = allSteps.stream()
                .filter(s -> s.getStepOrder() == 1)
                .findFirst()
                .orElseThrow(() -> new ConflictException("Level 1 approval step is missing"));
            if (step1.getStatus() != ApprovalRequestStatus.APPROVED) {
                throw new ConflictException("Cannot reject Level 2 before Level 1 is APPROVED");
            }
        }

        // 7 & 8. Apply rejection transactionally, cancel all later WAITING tasks, and write approval_history
        Instant now = Instant.now();
        String comments = decision.comments().trim();

        task.setStatus(ApprovalRequestStatus.REJECTED);
        task.setActionAt(now);
        task.setComments(comments);
        reqRepo.saveAndFlush(task);

        recordHistory(doc, task, caller, ApprovalAction.REJECTED, comments);

        for (ApprovalRequest laterStep : allSteps) {
            if (laterStep.getStepOrder() > task.getStepOrder()
                    && laterStep.getStatus() == ApprovalRequestStatus.WAITING) {
                String cancelReason = "Cancelled due to Level " + task.getStepOrder() + " rejection";
                laterStep.setStatus(ApprovalRequestStatus.CANCELLED);
                laterStep.setActionAt(now);
                laterStep.setComments(cancelReason);
                reqRepo.saveAndFlush(laterStep);
                recordHistory(doc, laterStep, caller, ApprovalAction.CANCELLED, cancelReason);
            }
        }

        doc.setStatus(DocumentStatus.REJECTED);
        Document savedDoc = docRepo.saveAndFlush(doc);
        notificationService.notifyDocumentRejected(savedDoc, task, comments);
        return toDocumentResponse(savedDoc);
    }

    private User requireSubmitterCaller() {
        User caller = currentUserService.requireActiveCurrentUser();
        if (!caller.hasRole(RoleName.SUBMITTER)) {
            throw new ForbiddenOperationException("Only SUBMITTER accounts can access submitter document operations");
        }
        return caller;
    }

    private User requireApproverCaller() {
        User caller = currentUserService.requireActiveCurrentUser();
        if (!caller.hasRole(RoleName.APPROVER)) {
            throw new ForbiddenOperationException("Only APPROVER accounts can access approval task operations");
        }
        return caller;
    }

    private void validateSubmissionTextFields(String title, String docTypeCode, String description) {
        if (!StringUtils.hasText(title) || title.trim().length() < 2 || title.trim().length() > 255) {
            throw new BadRequestException("Document title is required and must be between 2 and 255 characters");
        }
        if (!StringUtils.hasText(docTypeCode)) {
            throw new BadRequestException("Document type code is required");
        }
        if (description != null && description.length() > 5000) {
            throw new BadRequestException("Description must not exceed 5000 characters");
        }
    }

    private DocumentType resolveActiveDocumentType(String docTypeCode) {
        DocumentType docType = docTypeRepo.findByCodeIgnoreCase(docTypeCode.trim())
            .orElseThrow(() -> new ResourceNotFoundException("Document type not found: " + docTypeCode));
        if (!docType.isActive()) {
            throw new BadRequestException("Document type is inactive: " + docType.getCode());
        }
        return docType;
    }

    private List<User> resolveValidatedTwoStepApprovers(DocumentType docType) {
        List<WorkflowStep> steps = stepRepo.findByDocumentTypeIdAndActiveTrueOrderByStepOrderAsc(docType.getId());
        if (steps.size() != 2 || steps.get(0).getStepOrder() != 1 || steps.get(1).getStepOrder() != 2) {
            throw new ConflictException("Two-step approval workflow is not configured for " + docType.getCode());
        }
        User approver1 = steps.get(0).getApprover();
        User approver2 = steps.get(1).getApprover();
        if (approver1.getId().equals(approver2.getId())) {
            throw new ConflictException("Configured workflow approvers must be two distinct users");
        }
        if (!approver1.isActive() || !approver1.hasRole(RoleName.APPROVER)
                || !approver2.isActive() || !approver2.hasRole(RoleName.APPROVER)) {
            throw new ConflictException(
                "Workflow configuration for " + docType.getCode() + " contains an inactive or invalid approver"
            );
        }
        return List.of(approver1, approver2);
    }

    private DocumentResponse persistSubmittedDocument(
            User caller,
            DocumentType docType,
            User approver1,
            User approver2,
            String title,
            String description,
            String originalFilename,
            String storedFilename,
            String storagePath,
            String mimeType,
            long fileSize) {
        Document doc = new Document();
        doc.setTitle(title);
        doc.setDescription(description != null ? description.trim() : null);
        doc.setDocumentType(docType);
        doc.setSubmittedBy(caller);
        doc.setOriginalFilename(originalFilename);
        doc.setStoredFilename(storedFilename);
        doc.setStoragePath(storagePath);
        doc.setMimeType(mimeType);
        doc.setFileSize(fileSize);
        doc.setStatus(DocumentStatus.PENDING);
        doc = docRepo.saveAndFlush(doc);

        ApprovalRequest step1Req = new ApprovalRequest();
        step1Req.setDocument(doc);
        step1Req.setApprover(approver1);
        step1Req.setStepOrder(1);
        step1Req.setStatus(ApprovalRequestStatus.PENDING);
        step1Req.setAssignedAt(Instant.now());
        reqRepo.saveAndFlush(step1Req);

        ApprovalRequest step2Req = new ApprovalRequest();
        step2Req.setDocument(doc);
        step2Req.setApprover(approver2);
        step2Req.setStepOrder(2);
        step2Req.setStatus(ApprovalRequestStatus.WAITING);
        reqRepo.saveAndFlush(step2Req);

        recordHistory(doc, null, caller, ApprovalAction.SUBMITTED, "Document submitted for approval");
        notificationService.notifyTaskAssigned(approver1, doc, step1Req);

        return toDocumentResponse(doc);
    }

    private void registerRollbackFileCleanup(String storedFilename) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCompletion(int status) {
                    if (status == STATUS_ROLLED_BACK) {
                        fileStorageService.deleteQuietly(storedFilename);
                    }
                }
            });
        }
    }

    private Document loadAuthorizedDocumentEntity(Long documentId) {
        User caller = currentUserService.requireActiveCurrentUser();
        Document doc = docRepo.findById(documentId)
            .orElseThrow(() -> new ResourceNotFoundException("Document not found"));

        boolean isAdmin = caller.hasRole(RoleName.ADMIN);
        boolean isOwnerSubmitter = caller.hasRole(RoleName.SUBMITTER)
            && doc.getSubmittedBy().getId().equals(caller.getId());
        boolean isAssignedApprover = caller.hasRole(RoleName.APPROVER)
            && reqRepo.existsByDocumentIdAndApproverIdAndStatusIn(
                doc.getId(), caller.getId(), VISIBLE_APPROVER_STATUSES);

        if (!isAdmin && !isOwnerSubmitter && !isAssignedApprover) {
            throw new ForbiddenOperationException("You are not authorized to access this document");
        }

        return doc;
    }

    private void verifyAssignedApproverPermission(User caller, ApprovalRequest task) {
        if (!caller.hasRole(RoleName.APPROVER) || !task.getApprover().getId().equals(caller.getId())) {
            throw new ForbiddenOperationException(
                "Only the explicitly assigned approver is authorized to act on this task"
            );
        }
        if (caller.isMustChangePassword()) {
            throw new ForbiddenOperationException(
                "You must change your initial password before performing approval actions"
            );
        }
    }

    private void recordHistory(
            Document doc, ApprovalRequest req, User actor, ApprovalAction action, String comments) {
        ApprovalHistory history = new ApprovalHistory();
        history.setDocument(doc);
        history.setApprovalRequest(req);
        history.setActionBy(actor);
        history.setAction(action);
        history.setComments(comments);
        historyRepo.saveAndFlush(history);
    }

    private DocumentResponse toDocumentResponse(Document doc) {
        List<ApprovalRequest> requests = reqRepo.findByDocumentIdOrderByStepOrderAsc(doc.getId());
        List<ApprovalHistory> history = historyRepo.findByDocumentIdOrderByActionAtAsc(doc.getId());
        return DocumentResponse.fromEntity(doc, requests, history);
    }
}
