package com.approval.config;

import com.approval.entity.DocumentType;
import com.approval.entity.Role;
import com.approval.entity.RoleName;
import com.approval.entity.User;
import com.approval.entity.WorkflowStep;
import com.approval.repository.DocumentTypeRepository;
import com.approval.repository.RoleRepository;
import com.approval.repository.UserRepository;
import com.approval.repository.WorkflowStepRepository;
import java.util.List;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

@Component
public class AdminBootstrapRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminBootstrapRunner.class);

    public static final String INVOICE_REVIEWER_EMAIL = "invoice.reviewer@approval.com";
    public static final String INVOICE_MANAGER_EMAIL = "invoice.manager@approval.com";
    public static final String PURCHASE_REVIEWER_EMAIL = "purchase.reviewer@approval.com";
    public static final String PURCHASE_MANAGER_EMAIL = "purchase.manager@approval.com";

    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final DocumentTypeRepository documentTypeRepository;
    private final WorkflowStepRepository workflowStepRepository;
    private final PasswordEncoder passwordEncoder;

    @Value("${app.seed.admin-email:}")
    private String adminEmail;

    @Value("${app.seed.admin-password:}")
    private String adminPassword;

    @Value("${app.seed.admin-full-name:System Administrator}")
    private String adminFullName;

    @Value("${app.seed.invoice-reviewer-password:}")
    private String invoiceReviewerPassword;

    @Value("${app.seed.invoice-manager-password:}")
    private String invoiceManagerPassword;

    @Value("${app.seed.purchase-reviewer-password:}")
    private String purchaseReviewerPassword;

    @Value("${app.seed.purchase-manager-password:}")
    private String purchaseManagerPassword;

    public AdminBootstrapRunner(
            UserRepository userRepository,
            RoleRepository roleRepository,
            DocumentTypeRepository documentTypeRepository,
            WorkflowStepRepository workflowStepRepository,
            PasswordEncoder passwordEncoder) {
        this.userRepository = userRepository;
        this.roleRepository = roleRepository;
        this.documentTypeRepository = documentTypeRepository;
        this.workflowStepRepository = workflowStepRepository;
        this.passwordEncoder = passwordEncoder;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        bootstrapAdminIfConfigured(adminEmail, adminPassword, adminFullName);
        bootstrapDemoApproversIfConfigured(
            invoiceReviewerPassword,
            invoiceManagerPassword,
            purchaseReviewerPassword,
            purchaseManagerPassword
        );
    }

    @Transactional
    public Optional<User> bootstrapAdminIfConfigured(String email, String rawPassword, String fullName) {
        if (!StringUtils.hasText(email) || !StringUtils.hasText(rawPassword)) {
            log.info("Admin bootstrap skipped: ADMIN_EMAIL or ADMIN_PASSWORD environment variable not set.");
            return Optional.empty();
        }

        String normalizedEmail = email.trim().toLowerCase();
        Role adminRole = roleRepository.findByName(RoleName.ADMIN)
            .orElseThrow(() -> new IllegalStateException("Required ADMIN role not found in database seed."));

        Optional<User> existing = userRepository.findByEmailIgnoreCase(normalizedEmail);
        if (existing.isPresent()) {
            User user = existing.get();
            if (!user.hasRole(RoleName.ADMIN)) {
                user.addRole(adminRole);
                userRepository.save(user);
            }
            log.info("Admin account already exists for email: {}", normalizedEmail);
            return Optional.of(user);
        }

        User admin = new User();
        admin.setEmail(normalizedEmail);
        admin.setFullName(StringUtils.hasText(fullName) ? fullName.trim() : "System Administrator");
        admin.setPasswordHash(passwordEncoder.encode(rawPassword));
        admin.setActive(true);
        admin.setMustChangePassword(false);
        admin.addRole(adminRole);

        User saved = userRepository.save(admin);
        log.info("Provisioned initial ADMIN user for email: {}", normalizedEmail);
        return Optional.of(saved);
    }

    @Transactional
    public List<User> bootstrapDemoApproversIfConfigured(String sharedInitialPassword) {
        return bootstrapDemoApproversIfConfigured(
            sharedInitialPassword,
            sharedInitialPassword,
            sharedInitialPassword,
            sharedInitialPassword
        );
    }

    @Transactional
    public List<User> bootstrapDemoApproversIfConfigured(
            String invRevPass,
            String invMgrPass,
            String purRevPass,
            String purMgrPass) {
        if (!StringUtils.hasText(invRevPass)
                || !StringUtils.hasText(invMgrPass)
                || !StringUtils.hasText(purRevPass)
                || !StringUtils.hasText(purMgrPass)) {
            log.info("Demo approvers seed skipped: initial passwords not configured.");
            return List.of();
        }

        Role approverRole = roleRepository.findByName(RoleName.APPROVER)
            .orElseThrow(() -> new IllegalStateException("Required APPROVER role not found in database seed."));

        User invReviewer = ensureDemoApprover(
            INVOICE_REVIEWER_EMAIL, "Invoice Reviewer (Step 1)", invRevPass, approverRole);
        User invManager = ensureDemoApprover(
            INVOICE_MANAGER_EMAIL, "Invoice Manager (Step 2)", invMgrPass, approverRole);
        User purReviewer = ensureDemoApprover(
            PURCHASE_REVIEWER_EMAIL, "Purchase Reviewer (Step 1)", purRevPass, approverRole);
        User purManager = ensureDemoApprover(
            PURCHASE_MANAGER_EMAIL, "Purchase Manager (Step 2)", purMgrPass, approverRole);

        ensureWorkflowStepsForType("INVOICE", invReviewer, invManager);
        ensureWorkflowStepsForType("PURCHASE_REQUEST", purReviewer, purManager);

        return List.of(invReviewer, invManager, purReviewer, purManager);
    }

    private User ensureDemoApprover(String email, String fullName, String rawPassword, Role approverRole) {
        Optional<User> existing = userRepository.findByEmailIgnoreCase(email);
        if (existing.isPresent()) {
            User user = existing.get();
            if (!user.hasRole(RoleName.APPROVER)) {
                user.addRole(approverRole);
                return userRepository.saveAndFlush(user);
            }
            return user;
        }

        User approver = new User();
        approver.setEmail(email);
        approver.setFullName(fullName);
        approver.setPasswordHash(passwordEncoder.encode(rawPassword));
        approver.setActive(true);
        approver.setMustChangePassword(true);
        approver.addRole(approverRole);

        User saved = userRepository.saveAndFlush(approver);
        log.info("Seeded demo APPROVER account (mustChangePassword=true): {}", email);
        return saved;
    }

    private void ensureWorkflowStepsForType(String docTypeCode, User step1Approver, User step2Approver) {
        documentTypeRepository.findByCodeIgnoreCase(docTypeCode).ifPresent(docType -> {
            ensureSingleStep(docType, 1, step1Approver);
            ensureSingleStep(docType, 2, step2Approver);
        });
    }

    private void ensureSingleStep(DocumentType docType, int order, User defaultApprover) {
        if (workflowStepRepository.findByDocumentTypeIdAndStepOrder(docType.getId(), order).isEmpty()) {
            WorkflowStep step = new WorkflowStep();
            step.setDocumentType(docType);
            step.setStepOrder(order);
            step.setApprover(defaultApprover);
            step.setActive(true);
            workflowStepRepository.saveAndFlush(step);
        }
    }
}
