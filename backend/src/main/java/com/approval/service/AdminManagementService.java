package com.approval.service;

import com.approval.dto.common.PagedResponse;
import com.approval.dto.request.CreateApproverRequest;
import com.approval.dto.request.DocumentTypeRequest;
import com.approval.dto.request.ResetApproverPasswordRequest;
import com.approval.dto.request.UpdateApproverProfileRequest;
import com.approval.dto.request.UpdateDocumentTypeRequest;
import com.approval.dto.request.UpdateUserStatusRequest;
import com.approval.dto.request.WorkflowConfigRequest;
import com.approval.dto.response.AdminDashboardResponse;
import com.approval.dto.response.AdminDocumentTypeResponse;
import com.approval.dto.response.ApproverDetailResponse;
import com.approval.dto.response.DocumentResponse;
import com.approval.dto.response.UserSummaryResponse;
import com.approval.dto.response.WorkflowConfigResponse;
import com.approval.entity.Document;
import com.approval.entity.DocumentStatus;
import com.approval.entity.DocumentType;
import com.approval.entity.Role;
import com.approval.entity.RoleName;
import com.approval.entity.User;
import com.approval.entity.WorkflowStep;
import com.approval.exception.BadRequestException;
import com.approval.exception.ConflictException;
import com.approval.exception.ResourceNotFoundException;
import com.approval.repository.ApprovalHistoryRepository;
import com.approval.repository.ApprovalRequestRepository;
import com.approval.repository.DocumentRepository;
import com.approval.repository.DocumentTypeRepository;
import com.approval.repository.RoleRepository;
import com.approval.repository.UserRepository;
import com.approval.repository.WorkflowStepRepository;
import com.approval.security.CurrentUserService;
import java.util.List;
import java.util.Locale;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AdminManagementService {

    private final UserRepository userRepo;
    private final RoleRepository roleRepo;
    private final DocumentTypeRepository docTypeRepo;
    private final WorkflowStepRepository stepRepo;
    private final DocumentRepository docRepo;
    private final ApprovalRequestRepository reqRepo;
    private final ApprovalHistoryRepository historyRepo;
    private final PasswordEncoder encoder;
    private final CurrentUserService currentUserService;

    public AdminManagementService(
            UserRepository userRepo,
            RoleRepository roleRepo,
            DocumentTypeRepository docTypeRepo,
            WorkflowStepRepository stepRepo,
            DocumentRepository docRepo,
            ApprovalRequestRepository reqRepo,
            ApprovalHistoryRepository historyRepo,
            PasswordEncoder encoder,
            CurrentUserService currentUserService) {
        this.userRepo = userRepo;
        this.roleRepo = roleRepo;
        this.docTypeRepo = docTypeRepo;
        this.stepRepo = stepRepo;
        this.docRepo = docRepo;
        this.reqRepo = reqRepo;
        this.historyRepo = historyRepo;
        this.encoder = encoder;
        this.currentUserService = currentUserService;
    }

    @Transactional(readOnly = true)
    public AdminDashboardResponse getDashboardSummary() {
        currentUserService.requireActiveCurrentUser();
        long totalSubmitters = userRepo.countByRoleName(RoleName.SUBMITTER);
        long activeApprovers = userRepo.countActiveByRoleName(RoleName.APPROVER);
        long totalDocuments = docRepo.count();
        long pendingDocuments = docRepo.countByStatusIn(
            List.of(DocumentStatus.PENDING, DocumentStatus.IN_REVIEW));
        long approvedDocuments = docRepo.countByStatus(DocumentStatus.APPROVED);
        long rejectedDocuments = docRepo.countByStatus(DocumentStatus.REJECTED);

        List<DocumentResponse> recentSubmissions = docRepo.findTop10ByOrderBySubmittedAtDesc().stream()
            .map(this::mapDocumentResponse)
            .toList();

        return new AdminDashboardResponse(
            totalSubmitters,
            activeApprovers,
            totalDocuments,
            pendingDocuments,
            approvedDocuments,
            rejectedDocuments,
            recentSubmissions
        );
    }

    @Transactional
    public ApproverDetailResponse createApproverAccount(CreateApproverRequest req) {
        currentUserService.requireActiveCurrentUser();
        String email = req.email().trim().toLowerCase(Locale.ROOT);
        if (userRepo.existsByEmailIgnoreCase(email)) {
            throw new ConflictException("User email already exists: " + email);
        }

        Role approverRole = roleRepo.findByName(RoleName.APPROVER)
            .orElseThrow(() -> new IllegalStateException("APPROVER role missing"));

        User user = new User();
        user.setFullName(req.fullName().trim());
        user.setEmail(email);
        user.setPasswordHash(encoder.encode(req.password()));
        user.setActive(true);
        user.setMustChangePassword(req.mustChangePassword() == null || req.mustChangePassword());
        user.addRole(approverRole);

        User saved = userRepo.saveAndFlush(user);
        return toApproverDetail(saved);
    }

    @Transactional(readOnly = true)
    public List<ApproverDetailResponse> listApprovers() {
        currentUserService.requireActiveCurrentUser();
        return userRepo.findByRoleName(RoleName.APPROVER).stream()
            .map(this::toApproverDetail)
            .toList();
    }

    @Transactional
    public ApproverDetailResponse updateApproverProfile(Long approverId, UpdateApproverProfileRequest req) {
        currentUserService.requireActiveCurrentUser();
        User approver = findApproverOrThrow(approverId);

        String newEmail = req.email().trim().toLowerCase(Locale.ROOT);
        if (!approver.getEmail().equalsIgnoreCase(newEmail) && userRepo.existsByEmailIgnoreCase(newEmail)) {
            throw new ConflictException("Another account already uses email: " + newEmail);
        }

        approver.setFullName(req.fullName().trim());
        approver.setEmail(newEmail);
        return toApproverDetail(userRepo.saveAndFlush(approver));
    }

    @Transactional
    public ApproverDetailResponse updateApproverActiveStatus(Long approverId, UpdateUserStatusRequest req) {
        currentUserService.requireActiveCurrentUser();
        User approver = findApproverOrThrow(approverId);
        approver.setActive(req.active());
        return toApproverDetail(userRepo.saveAndFlush(approver));
    }

    @Transactional
    public ApproverDetailResponse resetApproverPassword(Long approverId, ResetApproverPasswordRequest req) {
        currentUserService.requireActiveCurrentUser();
        User approver = findApproverOrThrow(approverId);
        approver.setPasswordHash(encoder.encode(req.newTemporaryPassword()));
        approver.setMustChangePassword(true);
        return toApproverDetail(userRepo.saveAndFlush(approver));
    }

    @Transactional(readOnly = true)
    public PagedResponse<UserSummaryResponse> listAllUsers(int page, int size) {
        currentUserService.requireActiveCurrentUser();
        Page<User> users = userRepo.findAll(PageRequest.of(page, size, Sort.by("id").ascending()));
        return PagedResponse.from(users, UserSummaryResponse::fromEntity);
    }

    @Transactional
    public UserSummaryResponse updateUserActiveStatus(Long userId, UpdateUserStatusRequest req) {
        User caller = currentUserService.requireActiveCurrentUser();
        User target = userRepo.findById(userId)
            .orElseThrow(() -> new ResourceNotFoundException("User not found: " + userId));
        if (caller.getId().equals(target.getId()) && Boolean.FALSE.equals(req.active())) {
            throw new BadRequestException("Administrators cannot deactivate their own account");
        }
        target.setActive(req.active());
        return UserSummaryResponse.fromEntity(userRepo.saveAndFlush(target));
    }

    @Transactional(readOnly = true)
    public List<AdminDocumentTypeResponse> listAdminDocumentTypes() {
        currentUserService.requireActiveCurrentUser();
        return docTypeRepo.findAll(Sort.by("id").ascending()).stream()
            .map(dt -> AdminDocumentTypeResponse.from(
                dt, stepRepo.findByDocumentTypeIdOrderByStepOrderAsc(dt.getId())))
            .toList();
    }

    @Transactional
    public AdminDocumentTypeResponse createAdminDocumentType(DocumentTypeRequest req) {
        currentUserService.requireActiveCurrentUser();
        String code = req.code().trim().toUpperCase(Locale.ROOT);
        if (docTypeRepo.findByCodeIgnoreCase(code).isPresent()) {
            throw new ConflictException("Document type already exists with code: " + code);
        }

        DocumentType dt = new DocumentType();
        dt.setCode(code);
        dt.setName(req.name().trim());
        dt.setDescription(req.description() != null ? req.description().trim() : null);
        dt.setActive(req.active() == null || req.active());
        dt.setAllowedExtensions(DocumentType.normalizeAllowedExtensionsCsv(req.allowedExtensions(), "pdf,docx"));

        DocumentType saved = docTypeRepo.saveAndFlush(dt);
        return AdminDocumentTypeResponse.from(saved, List.of());
    }

    @Transactional
    public AdminDocumentTypeResponse updateAdminDocumentType(Long id, UpdateDocumentTypeRequest req) {
        currentUserService.requireActiveCurrentUser();
        DocumentType dt = docTypeRepo.findById(id)
            .orElseThrow(() -> new ResourceNotFoundException("Document type not found: " + id));

        if (req.code() != null && !req.code().isBlank()) {
            String normalizedCode = req.code().trim().toUpperCase(Locale.ROOT);
            if (!dt.getCode().equalsIgnoreCase(normalizedCode)
                    && docTypeRepo.findByCodeIgnoreCase(normalizedCode).isPresent()) {
                throw new ConflictException("Document type already exists with code: " + normalizedCode);
            }
            dt.setCode(normalizedCode);
        }

        dt.setName(req.name().trim());
        dt.setDescription(req.description() != null ? req.description().trim() : null);
        dt.setActive(req.active());
        dt.setAllowedExtensions(DocumentType.normalizeAllowedExtensionsCsv(req.allowedExtensions(), dt.getAllowedExtensions()));

        DocumentType saved = docTypeRepo.saveAndFlush(dt);
        List<WorkflowStep> steps = stepRepo.findByDocumentTypeIdOrderByStepOrderAsc(saved.getId());
        return AdminDocumentTypeResponse.from(saved, steps);
    }

    @Transactional(readOnly = true)
    public WorkflowConfigResponse getWorkflowByDocumentTypeId(Long id) {
        currentUserService.requireActiveCurrentUser();
        DocumentType dt = docTypeRepo.findById(id)
            .orElseThrow(() -> new ResourceNotFoundException("Document type not found: " + id));
        List<WorkflowStep> steps = stepRepo.findByDocumentTypeIdOrderByStepOrderAsc(dt.getId());
        return WorkflowConfigResponse.from(dt, steps);
    }

    @Transactional
    public WorkflowConfigResponse configureWorkflowByDocumentTypeId(Long id, WorkflowConfigRequest req) {
        currentUserService.requireActiveCurrentUser();
        DocumentType docType = docTypeRepo.findById(id)
            .orElseThrow(() -> new ResourceNotFoundException("Document type not found: " + id));
        return applyTwoStepWorkflow(docType, req);
    }

    @Transactional(readOnly = true)
    public List<WorkflowConfigResponse> listWorkflowConfigs() {
        currentUserService.requireActiveCurrentUser();
        return docTypeRepo.findAll(Sort.by("code").ascending()).stream()
            .map(dt -> WorkflowConfigResponse.from(dt, stepRepo.findByDocumentTypeIdOrderByStepOrderAsc(dt.getId())))
            .toList();
    }

    @Transactional
    public WorkflowConfigResponse configureTwoStepWorkflow(String docTypeCode, WorkflowConfigRequest req) {
        currentUserService.requireActiveCurrentUser();
        DocumentType docType = docTypeRepo.findByCodeIgnoreCase(docTypeCode.trim())
            .orElseThrow(() -> new ResourceNotFoundException("Document type not found: " + docTypeCode));
        return applyTwoStepWorkflow(docType, req);
    }

    private WorkflowConfigResponse applyTwoStepWorkflow(DocumentType docType, WorkflowConfigRequest req) {
        if (req.approver1Id().equals(req.approver2Id())) {
            throw new BadRequestException("Level 1 and Level 2 approvers must be different users");
        }

        User firstApprover = requireActiveApprover(req.approver1Id(), "Level 1");
        User secondApprover = requireActiveApprover(req.approver2Id(), "Level 2");

        upsertStep(docType, 1, firstApprover);
        upsertStep(docType, 2, secondApprover);

        List<WorkflowStep> steps = stepRepo.findByDocumentTypeIdOrderByStepOrderAsc(docType.getId());
        return WorkflowConfigResponse.from(docType, steps);
    }

    private User findApproverOrThrow(Long approverId) {
        User user = userRepo.findById(approverId)
            .orElseThrow(() -> new ResourceNotFoundException("Approver not found: " + approverId));
        if (!user.hasRole(RoleName.APPROVER)) {
            throw new BadRequestException("Specified user is not an APPROVER");
        }
        return user;
    }

    private ApproverDetailResponse toApproverDetail(User user) {
        List<String> assignments = stepRepo.findByApproverIdOrderByStepOrderAsc(user.getId()).stream()
            .filter(WorkflowStep::isActive)
            .map(s -> s.getDocumentType().getCode() + " (Step " + s.getStepOrder() + ")")
            .toList();
        return ApproverDetailResponse.fromEntity(user, assignments);
    }

    private DocumentResponse mapDocumentResponse(Document doc) {
        return DocumentResponse.fromEntity(
            doc,
            reqRepo.findByDocumentIdOrderByStepOrderAsc(doc.getId()),
            historyRepo.findByDocumentIdOrderByActionAtAsc(doc.getId())
        );
    }

    private User requireActiveApprover(Long userId, String stepLabel) {
        User user = userRepo.findById(userId)
            .orElseThrow(() -> new ResourceNotFoundException(stepLabel + " approver user not found: " + userId));
        if (!user.isActive()) {
            throw new BadRequestException(stepLabel + " approver account is inactive");
        }
        if (!user.hasRole(RoleName.APPROVER)) {
            throw new BadRequestException(stepLabel + " user does not hold APPROVER role");
        }
        return user;
    }

    private void upsertStep(DocumentType docType, int order, User approver) {
        WorkflowStep step = stepRepo.findByDocumentTypeIdAndStepOrder(docType.getId(), order)
            .orElseGet(WorkflowStep::new);
        step.setDocumentType(docType);
        step.setStepOrder(order);
        step.setApprover(approver);
        step.setActive(true);
        stepRepo.saveAndFlush(step);
    }
}
