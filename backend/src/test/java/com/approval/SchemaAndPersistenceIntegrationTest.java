package com.approval;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.approval.config.AdminBootstrapRunner;
import com.approval.entity.ApprovalAction;
import com.approval.entity.ApprovalHistory;
import com.approval.entity.ApprovalRequest;
import com.approval.entity.ApprovalRequestStatus;
import com.approval.entity.Document;
import com.approval.entity.DocumentStatus;
import com.approval.entity.DocumentType;
import com.approval.entity.Role;
import com.approval.entity.RoleName;
import com.approval.entity.User;
import com.approval.entity.UserRole;
import com.approval.entity.WorkflowStep;
import com.approval.repository.ApprovalHistoryRepository;
import com.approval.repository.ApprovalRequestRepository;
import com.approval.repository.DocumentRepository;
import com.approval.repository.DocumentTypeRepository;
import com.approval.repository.RoleRepository;
import com.approval.repository.UserRepository;
import com.approval.repository.UserRoleRepository;
import com.approval.repository.WorkflowStepRepository;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class SchemaAndPersistenceIntegrationTest {

    @Autowired
    private RoleRepository roleRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private UserRoleRepository userRoleRepository;

    @Autowired
    private DocumentTypeRepository documentTypeRepository;

    @Autowired
    private WorkflowStepRepository workflowStepRepository;

    @Autowired
    private DocumentRepository documentRepository;

    @Autowired
    private ApprovalRequestRepository approvalRequestRepository;

    @Autowired
    private ApprovalHistoryRepository approvalHistoryRepository;

    @Autowired
    private AdminBootstrapRunner adminBootstrapRunner;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Test
    void verifiesSeededRolesAndInitialDocumentTypes() {
        List<Role> roles = roleRepository.findAll();
        assertThat(roles)
            .extracting(Role::getName)
            .containsExactlyInAnyOrder(RoleName.SUBMITTER, RoleName.ADMIN, RoleName.APPROVER);

        Optional<DocumentType> invoice = documentTypeRepository.findByCodeIgnoreCase("INVOICE");
        Optional<DocumentType> purchaseRequest = documentTypeRepository.findByCodeIgnoreCase("PURCHASE_REQUEST");
        Optional<DocumentType> leaveRequest = documentTypeRepository.findByCodeIgnoreCase("EMPLOYEE_LEAVE_REQUEST");

        assertThat(invoice).isPresent();
        assertThat(invoice.get().isActive()).isTrue();
        assertThat(invoice.get().getName()).isEqualTo("Invoice");

        assertThat(purchaseRequest).isPresent();
        assertThat(purchaseRequest.get().isActive()).isTrue();
        assertThat(purchaseRequest.get().getName()).isEqualTo("Purchase Request");

        assertThat(leaveRequest).isPresent();
        assertThat(leaveRequest.get().isActive()).isTrue();
        assertThat(leaveRequest.get().getName()).isEqualTo("Employee Leave Request");
        assertThat(leaveRequest.get().getAllowedExtensionList()).containsExactly("pdf", "docx");
    }

    @Test
    void configurableAdminBootstrapCreatesEncryptedAdminAndSkipsWhenUnconfigured() {
        Optional<User> skipped = adminBootstrapRunner.bootstrapAdminIfConfigured("", "", "No Admin");
        assertThat(skipped).isEmpty();

        String rawSecret = "DynamicTestOnlyAdminPass!2026";
        Optional<User> bootstrapped = adminBootstrapRunner.bootstrapAdminIfConfigured(
            "bootstrap-admin@approval.local",
            rawSecret,
            "Bootstrapped Admin"
        );

        assertThat(bootstrapped).isPresent();
        User admin = bootstrapped.get();
        assertThat(admin.getId()).isNotNull();
        assertThat(admin.getPasswordHash()).isNotEqualTo(rawSecret);
        assertThat(passwordEncoder.matches(rawSecret, admin.getPasswordHash())).isTrue();
        assertThat(admin.hasRole(RoleName.ADMIN)).isTrue();
        assertThat(admin.isActive()).isTrue();
        assertThat(admin.isMustChangePassword()).isFalse();

        // Idempotency check
        Optional<User> secondCall = adminBootstrapRunner.bootstrapAdminIfConfigured(
            "bootstrap-admin@approval.local",
            "DifferentPassShouldNotOverwrite",
            "Bootstrapped Admin"
        );
        assertThat(secondCall).isPresent();
        assertThat(secondCall.get().getId()).isEqualTo(admin.getId());
        assertThat(passwordEncoder.matches(rawSecret, secondCall.get().getPasswordHash())).isTrue();
    }

    @Test
    void persistsAndLinksAllEightEntitiesWithConstraints() {
        Role submitterRole = roleRepository.findByName(RoleName.SUBMITTER).orElseThrow();
        Role approverRole = roleRepository.findByName(RoleName.APPROVER).orElseThrow();
        DocumentType invoiceType = documentTypeRepository.findByCodeIgnoreCase("INVOICE").orElseThrow();

        User submitter = createUser("submitter1@approval.local", "Alice Submitter", submitterRole, false);
        User approver1 = createUser("invoice.approver1@approval.local", "Bob Approver 1", approverRole, true);
        User approver2 = createUser("invoice.approver2@approval.local", "Carol Approver 2", approverRole, true);

        // Verify composite primary key rows in user_roles
        List<UserRole> submitterRoles = userRoleRepository.findByIdUserId(submitter.getId());
        assertThat(submitterRoles).hasSize(1);
        assertThat(submitterRoles.get(0).getId().getRoleId()).isEqualTo(submitterRole.getId());

        // Persist workflow_steps (Step 1 and Step 2)
        WorkflowStep step1 = new WorkflowStep();
        step1.setDocumentType(invoiceType);
        step1.setApprover(approver1);
        step1.setStepOrder(1);
        step1.setActive(true);
        workflowStepRepository.saveAndFlush(step1);

        WorkflowStep step2 = new WorkflowStep();
        step2.setDocumentType(invoiceType);
        step2.setApprover(approver2);
        step2.setStepOrder(2);
        step2.setActive(true);
        workflowStepRepository.saveAndFlush(step2);

        List<WorkflowStep> configuredSteps =
            workflowStepRepository.findByDocumentTypeIdOrderByStepOrderAsc(invoiceType.getId());
        assertThat(configuredSteps).hasSize(2);
        assertThat(configuredSteps.get(0).getApprover().getEmail()).isEqualTo("invoice.approver1@approval.local");
        assertThat(configuredSteps.get(1).getApprover().getEmail()).isEqualTo("invoice.approver2@approval.local");

        // Persist document
        Document doc = new Document();
        doc.setTitle("Q4 Cloud Hosting Invoice");
        doc.setDescription("Monthly infrastructure invoice for November");
        doc.setDocumentType(invoiceType);
        doc.setSubmittedBy(submitter);
        doc.setOriginalFilename("invoice-nov.pdf");
        doc.setStoredFilename("uuid-invoice-nov.pdf");
        doc.setStoragePath("uploads/2026/11/uuid-invoice-nov.pdf");
        doc.setMimeType("application/pdf");
        doc.setFileSize(48120L);
        doc.setStatus(DocumentStatus.IN_REVIEW);
        doc = documentRepository.saveAndFlush(doc);

        assertThat(doc.getId()).isNotNull();
        assertThat(doc.getSubmittedAt()).isNotNull();

        // Persist approval_requests for Step 1 (PENDING) and Step 2 (WAITING)
        ApprovalRequest req1 = new ApprovalRequest();
        req1.setDocument(doc);
        req1.setApprover(approver1);
        req1.setStepOrder(1);
        req1.setStatus(ApprovalRequestStatus.PENDING);
        req1.setAssignedAt(Instant.now());
        req1 = approvalRequestRepository.saveAndFlush(req1);

        ApprovalRequest req2 = new ApprovalRequest();
        req2.setDocument(doc);
        req2.setApprover(approver2);
        req2.setStepOrder(2);
        req2.setStatus(ApprovalRequestStatus.WAITING);
        req2 = approvalRequestRepository.saveAndFlush(req2);

        List<ApprovalRequest> requests = approvalRequestRepository.findByDocumentIdOrderByStepOrderAsc(doc.getId());
        assertThat(requests).hasSize(2);
        assertThat(requests.get(0).getStatus()).isEqualTo(ApprovalRequestStatus.PENDING);
        assertThat(requests.get(1).getStatus()).isEqualTo(ApprovalRequestStatus.WAITING);

        // Persist approval_history (submission with nullable approval_request_id, then step 1 approval)
        ApprovalHistory submitHistory = new ApprovalHistory();
        submitHistory.setDocument(doc);
        submitHistory.setApprovalRequest(null);
        submitHistory.setActionBy(submitter);
        submitHistory.setAction(ApprovalAction.SUBMITTED);
        submitHistory.setComments("Initial invoice submission");
        approvalHistoryRepository.saveAndFlush(submitHistory);

        ApprovalHistory approveHistory = new ApprovalHistory();
        approveHistory.setDocument(doc);
        approveHistory.setApprovalRequest(req1);
        approveHistory.setActionBy(approver1);
        approveHistory.setAction(ApprovalAction.APPROVED);
        approveHistory.setComments("Verified line items");
        approvalHistoryRepository.saveAndFlush(approveHistory);

        List<ApprovalHistory> historyList = approvalHistoryRepository.findByDocumentIdOrderByActionAtAsc(doc.getId());
        assertThat(historyList).hasSize(2);
        assertThat(historyList.get(0).getApprovalRequest()).isNull();
        assertThat(historyList.get(0).getAction()).isEqualTo(ApprovalAction.SUBMITTED);
        assertThat(historyList.get(1).getApprovalRequest().getId()).isEqualTo(req1.getId());
        assertThat(historyList.get(1).getAction()).isEqualTo(ApprovalAction.APPROVED);
    }

    @Test
    void enforcesUniqueConstraintOnDocumentIdAndStepOrder() {
        Role submitterRole = roleRepository.findByName(RoleName.SUBMITTER).orElseThrow();
        Role approverRole = roleRepository.findByName(RoleName.APPROVER).orElseThrow();
        DocumentType prType = documentTypeRepository.findByCodeIgnoreCase("PURCHASE_REQUEST").orElseThrow();

        User submitter = createUser("sub-dup@approval.local", "Sub Dup", submitterRole, false);
        User approver = createUser("app-dup@approval.local", "App Dup", approverRole, false);

        Document doc = new Document();
        doc.setTitle("PR-101");
        doc.setDocumentType(prType);
        doc.setSubmittedBy(submitter);
        doc.setOriginalFilename("pr.pdf");
        doc.setStoredFilename("uuid-pr.pdf");
        doc.setStoragePath("uploads/uuid-pr.pdf");
        doc.setMimeType("application/pdf");
        doc.setFileSize(1024L);
        doc.setStatus(DocumentStatus.PENDING);
        doc = documentRepository.saveAndFlush(doc);

        ApprovalRequest first = new ApprovalRequest();
        first.setDocument(doc);
        first.setApprover(approver);
        first.setStepOrder(1);
        first.setStatus(ApprovalRequestStatus.PENDING);
        approvalRequestRepository.saveAndFlush(first);

        ApprovalRequest duplicateStep = new ApprovalRequest();
        duplicateStep.setDocument(doc);
        duplicateStep.setApprover(approver);
        duplicateStep.setStepOrder(1);
        duplicateStep.setStatus(ApprovalRequestStatus.WAITING);

        assertThatThrownBy(() -> approvalRequestRepository.saveAndFlush(duplicateStep))
            .isInstanceOf(DataIntegrityViolationException.class);
    }

    private User createUser(String email, String fullName, Role role, boolean mustChangePassword) {
        User user = new User();
        user.setEmail(email);
        user.setFullName(fullName);
        user.setPasswordHash(passwordEncoder.encode("TempPass!123"));
        user.setActive(true);
        user.setMustChangePassword(mustChangePassword);
        user.addRole(role);
        return userRepository.saveAndFlush(user);
    }
}
