package com.approval;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.approval.dto.request.ApprovalDecisionRequest;
import com.approval.dto.response.DocumentResponse;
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
import com.approval.exception.BadRequestException;
import com.approval.exception.ConflictException;
import com.approval.exception.ForbiddenOperationException;
import com.approval.repository.ApprovalHistoryRepository;
import com.approval.repository.ApprovalRequestRepository;
import com.approval.repository.DocumentRepository;
import com.approval.repository.DocumentTypeRepository;
import com.approval.repository.WorkflowStepRepository;
import com.approval.security.CurrentUserService;
import com.approval.security.JwtService;
import com.approval.security.TokenBlacklistService;
import com.approval.service.DocumentWorkflowService;
import com.approval.service.FileStorageService;
import com.approval.service.FileStorageService.StoredFileResult;
import com.approval.service.NotificationService;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.io.Resource;
import org.springframework.mock.web.MockMultipartFile;

@ExtendWith(MockitoExtension.class)
class ApprovalUnitTest {

    private static final String VALID_SECRET = "unit-test-jwt-secret-key-with-at-least-32-bytes";

    @TempDir
    Path tempStorageDir;

    @Mock
    private DocumentRepository docRepo;

    @Mock
    private DocumentTypeRepository docTypeRepo;

    @Mock
    private WorkflowStepRepository stepRepo;

    @Mock
    private ApprovalRequestRepository reqRepo;

    @Mock
    private ApprovalHistoryRepository historyRepo;

    @Mock
    private CurrentUserService currentUserService;

    @Mock
    private NotificationService notificationService;

    private DocumentWorkflowService workflowService;

    @BeforeEach
    void setUpWorkflowService() {
        FileStorageService fileStorageService = new FileStorageService(tempStorageDir.toString(), 1024 * 1024L);
        workflowService = new DocumentWorkflowService(
            docRepo,
            docTypeRepo,
            stepRepo,
            reqRepo,
            historyRepo,
            currentUserService,
            fileStorageService,
            notificationService
        );
    }

    // ---- JwtService Unit Tests ----

    @Test
    void jwtService_rejectsShortSecret() {
        assertThatThrownBy(() -> new JwtService("too-short-secret", 60000L))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("at least 32 bytes");
    }

    @Test
    void jwtService_generatesAndValidatesTokenAndRejectsTamperingOrExpiry() {
        JwtService jwtService = new JwtService(VALID_SECRET, 3600_000L);
        User user = createUser(10L, "unit.user@approval.local", "Unit User", RoleName.APPROVER);

        String token = jwtService.generateToken(user);

        assertThat(jwtService.isTokenValid(token)).isTrue();
        assertThat(jwtService.extractEmail(token)).isEqualTo("unit.user@approval.local");
        assertThat(jwtService.extractExpiration(token)).isAfter(Instant.now());

        String tampered = token.substring(0, token.length() - 2) + "xx";
        assertThat(jwtService.isTokenValid(tampered)).isFalse();

        JwtService otherKeyService = new JwtService("another-distinct-jwt-secret-with-32-plus-bytes", 3600_000L);
        assertThat(otherKeyService.isTokenValid(token)).isFalse();

        JwtService expiredJwtService = new JwtService(VALID_SECRET, -5000L);
        String expiredToken = expiredJwtService.generateToken(user);
        assertThat(expiredJwtService.isTokenValid(expiredToken)).isFalse();
    }

    // ---- TokenBlacklistService Unit Tests ----

    @Test
    void tokenBlacklistService_revokesAndPrunesExpiredTokens() {
        TokenBlacklistService blacklistService = new TokenBlacklistService();
        String activeToken = "jwt-token-active";
        String expiredToken = "jwt-token-expired";

        assertThat(blacklistService.isRevoked(activeToken)).isFalse();

        blacklistService.revokeToken(activeToken, Instant.now().plusSeconds(300));
        assertThat(blacklistService.isRevoked(activeToken)).isTrue();

        blacklistService.revokeToken(expiredToken, Instant.now().minusSeconds(60));
        assertThat(blacklistService.isRevoked(expiredToken)).isFalse();
    }

    // ---- FileStorageService Unit Tests ----

    @Test
    void fileStorageService_storesValidPdfAndDocxAndCleansUpSafely() throws Exception {
        FileStorageService storage = new FileStorageService(tempStorageDir.toString(), 512 * 1024L);

        byte[] pdfBytes = "%PDF-1.4\n%unit test pdf\n%%EOF\n".getBytes(StandardCharsets.UTF_8);
        MockMultipartFile pdfFile = new MockMultipartFile(
            "file",
            "invoice-q1.pdf",
            FileStorageService.MIME_PDF,
            pdfBytes
        );

        StoredFileResult storedPdf = storage.validateAndStore(pdfFile);
        assertThat(storedPdf.originalFilename()).isEqualTo("invoice-q1.pdf");
        assertThat(storedPdf.storedFilename()).endsWith(".pdf");
        assertThat(storedPdf.storedFilename()).isNotEqualTo("invoice-q1.pdf");
        assertThat(storedPdf.verifiedMimeType()).isEqualTo(FileStorageService.MIME_PDF);

        Resource loaded = storage.loadAsResource(storedPdf.storedFilename());
        assertThat(loaded.exists()).isTrue();
        assertThat(loaded.contentLength()).isEqualTo(pdfBytes.length);

        storage.deleteQuietly(storedPdf.storedFilename());
        assertThat(Files.exists(tempStorageDir.resolve(storedPdf.storedFilename()))).isFalse();

        byte[] docxBytes = createMinimalValidDocxBytes();
        MockMultipartFile docxFile = new MockMultipartFile(
            "file",
            "purchase-req.docx",
            FileStorageService.MIME_DOCX,
            docxBytes
        );
        StoredFileResult storedDocx = storage.validateAndStore(docxFile);
        assertThat(storedDocx.storedFilename()).endsWith(".docx");
        assertThat(storedDocx.verifiedMimeType()).isEqualTo(FileStorageService.MIME_DOCX);
        storage.deleteQuietly(storedDocx.storedFilename());
    }

    @Test
    void fileStorageService_rejectsInvalidExtensionSpoofedBytesTraversalAndOversize() {
        FileStorageService storage = new FileStorageService(tempStorageDir.toString(), 128L);

        MockMultipartFile exeFile = new MockMultipartFile(
            "file",
            "payload.exe",
            "application/octet-stream",
            "MZ-executable".getBytes(StandardCharsets.UTF_8)
        );
        assertThatThrownBy(() -> storage.validateAndStore(exeFile))
            .isInstanceOf(BadRequestException.class)
            .hasMessageContaining("PDF and DOCX");

        MockMultipartFile spoofedPdf = new MockMultipartFile(
            "file",
            "fake.pdf",
            FileStorageService.MIME_PDF,
            "NOT_A_PDF_HEADER".getBytes(StandardCharsets.UTF_8)
        );
        assertThatThrownBy(() -> storage.validateAndStore(spoofedPdf))
            .isInstanceOf(BadRequestException.class)
            .hasMessageContaining("signature");

        MockMultipartFile traversalFile = new MockMultipartFile(
            "file",
            "../../etc/passwd.pdf",
            FileStorageService.MIME_PDF,
            "%PDF-1.4\n".getBytes(StandardCharsets.UTF_8)
        );
        assertThatThrownBy(() -> storage.validateAndStore(traversalFile))
            .isInstanceOf(BadRequestException.class)
            .hasMessageContaining("path traversal");

        byte[] oversized = new byte[256];
        System.arraycopy("%PDF-1.4".getBytes(StandardCharsets.US_ASCII), 0, oversized, 0, 8);
        MockMultipartFile largePdf = new MockMultipartFile(
            "file",
            "large.pdf",
            FileStorageService.MIME_PDF,
            oversized
        );
        assertThatThrownBy(() -> storage.validateAndStore(largePdf))
            .isInstanceOf(BadRequestException.class)
            .hasMessageContaining("exceeds maximum allowed size");
    }

    // ---- DocumentWorkflowService Unit Tests ----

    @Test
    void approveTask_level1PromotesLevel2AndSetsInReviewAndNotifies() {
        User submitter = createUser(1L, "sub@approval.local", "Submitter", RoleName.SUBMITTER);
        User approver1 = createUser(2L, "l1@approval.local", "Approver One", RoleName.APPROVER);
        User approver2 = createUser(3L, "l2@approval.local", "Approver Two", RoleName.APPROVER);
        Document doc = createDocument(100L, submitter, DocumentStatus.PENDING);

        ApprovalRequest step1 = createApprovalRequest(201L, doc, approver1, 1, ApprovalRequestStatus.PENDING);
        ApprovalRequest step2 = createApprovalRequest(202L, doc, approver2, 2, ApprovalRequestStatus.WAITING);

        when(currentUserService.requireActiveCurrentUser()).thenReturn(approver1);
        when(reqRepo.findByIdForUpdate(201L)).thenReturn(Optional.of(step1));
        when(docRepo.findByIdForUpdate(100L)).thenReturn(Optional.of(doc));
        when(reqRepo.findByDocumentIdForUpdate(100L)).thenReturn(List.of(step1, step2));
        when(reqRepo.saveAndFlush(any(ApprovalRequest.class))).thenAnswer(inv -> inv.getArgument(0));
        when(docRepo.saveAndFlush(any(Document.class))).thenAnswer(inv -> inv.getArgument(0));
        when(historyRepo.saveAndFlush(any(ApprovalHistory.class))).thenAnswer(inv -> inv.getArgument(0));
        when(reqRepo.findByDocumentIdOrderByStepOrderAsc(100L)).thenReturn(List.of(step1, step2));
        when(historyRepo.findByDocumentIdOrderByActionAtAsc(100L)).thenReturn(List.of());

        DocumentResponse response = workflowService.approveTask(201L, new ApprovalDecisionRequest("L1 verified"));

        assertThat(response.status()).isEqualTo(DocumentStatus.IN_REVIEW);
        assertThat(step1.getStatus()).isEqualTo(ApprovalRequestStatus.APPROVED);
        assertThat(step2.getStatus()).isEqualTo(ApprovalRequestStatus.PENDING);
        assertThat(step2.getAssignedAt()).isNotNull();
        verify(notificationService).notifyTaskAssigned(approver2, doc, step2);
        verify(notificationService, never()).notifyDocumentApproved(any());
    }

    @Test
    void approveTask_level2ApprovesDocumentAndNotifiesSubmitter() {
        User submitter = createUser(1L, "sub@approval.local", "Submitter", RoleName.SUBMITTER);
        User approver1 = createUser(2L, "l1@approval.local", "Approver One", RoleName.APPROVER);
        User approver2 = createUser(3L, "l2@approval.local", "Approver Two", RoleName.APPROVER);
        Document doc = createDocument(101L, submitter, DocumentStatus.IN_REVIEW);

        ApprovalRequest step1 = createApprovalRequest(203L, doc, approver1, 1, ApprovalRequestStatus.APPROVED);
        ApprovalRequest step2 = createApprovalRequest(204L, doc, approver2, 2, ApprovalRequestStatus.PENDING);

        when(currentUserService.requireActiveCurrentUser()).thenReturn(approver2);
        when(reqRepo.findByIdForUpdate(204L)).thenReturn(Optional.of(step2));
        when(docRepo.findByIdForUpdate(101L)).thenReturn(Optional.of(doc));
        when(reqRepo.findByDocumentIdForUpdate(101L)).thenReturn(List.of(step1, step2));
        when(reqRepo.saveAndFlush(any(ApprovalRequest.class))).thenAnswer(inv -> inv.getArgument(0));
        when(docRepo.saveAndFlush(any(Document.class))).thenAnswer(inv -> inv.getArgument(0));
        when(historyRepo.saveAndFlush(any(ApprovalHistory.class))).thenAnswer(inv -> inv.getArgument(0));
        when(reqRepo.findByDocumentIdOrderByStepOrderAsc(101L)).thenReturn(List.of(step1, step2));
        when(historyRepo.findByDocumentIdOrderByActionAtAsc(101L)).thenReturn(List.of());

        DocumentResponse response = workflowService.approveTask(204L, new ApprovalDecisionRequest("Final sign-off"));

        assertThat(response.status()).isEqualTo(DocumentStatus.APPROVED);
        assertThat(step2.getStatus()).isEqualTo(ApprovalRequestStatus.APPROVED);
        verify(notificationService).notifyDocumentApproved(doc);
    }

    @Test
    void rejectTask_level1CancelsLevel2RejectsDocumentAndRequiresComment() {
        User submitter = createUser(1L, "sub@approval.local", "Submitter", RoleName.SUBMITTER);
        User approver1 = createUser(2L, "l1@approval.local", "Approver One", RoleName.APPROVER);
        User approver2 = createUser(3L, "l2@approval.local", "Approver Two", RoleName.APPROVER);
        Document doc = createDocument(102L, submitter, DocumentStatus.PENDING);

        ApprovalRequest step1 = createApprovalRequest(205L, doc, approver1, 1, ApprovalRequestStatus.PENDING);
        ApprovalRequest step2 = createApprovalRequest(206L, doc, approver2, 2, ApprovalRequestStatus.WAITING);

        when(currentUserService.requireActiveCurrentUser()).thenReturn(approver1);
        when(reqRepo.findByIdForUpdate(205L)).thenReturn(Optional.of(step1));
        when(docRepo.findByIdForUpdate(102L)).thenReturn(Optional.of(doc));
        when(reqRepo.findByDocumentIdForUpdate(102L)).thenReturn(List.of(step1, step2));

        assertThatThrownBy(() -> workflowService.rejectTask(205L, new ApprovalDecisionRequest("   ")))
            .isInstanceOf(BadRequestException.class)
            .hasMessageContaining("rejection comment is required");

        when(reqRepo.saveAndFlush(any(ApprovalRequest.class))).thenAnswer(inv -> inv.getArgument(0));
        when(docRepo.saveAndFlush(any(Document.class))).thenAnswer(inv -> inv.getArgument(0));
        when(historyRepo.saveAndFlush(any(ApprovalHistory.class))).thenAnswer(inv -> inv.getArgument(0));
        when(reqRepo.findByDocumentIdOrderByStepOrderAsc(102L)).thenReturn(List.of(step1, step2));
        when(historyRepo.findByDocumentIdOrderByActionAtAsc(102L)).thenReturn(List.of());

        DocumentResponse response = workflowService.rejectTask(205L, new ApprovalDecisionRequest("Missing PO reference"));

        assertThat(response.status()).isEqualTo(DocumentStatus.REJECTED);
        assertThat(step1.getStatus()).isEqualTo(ApprovalRequestStatus.REJECTED);
        assertThat(step2.getStatus()).isEqualTo(ApprovalRequestStatus.CANCELLED);

        ArgumentCaptor<ApprovalHistory> historyCaptor = ArgumentCaptor.forClass(ApprovalHistory.class);
        verify(historyRepo, org.mockito.Mockito.times(2)).saveAndFlush(historyCaptor.capture());
        assertThat(historyCaptor.getAllValues())
            .extracting(ApprovalHistory::getAction)
            .containsExactly(ApprovalAction.REJECTED, ApprovalAction.CANCELLED);
        verify(notificationService).notifyDocumentRejected(doc, step1, "Missing PO reference");
    }

    @Test
    void approveTask_forbidsAdminOrWrongApproverAndBlocksSkippingLevel1() {
        User submitter = createUser(1L, "sub@approval.local", "Submitter", RoleName.SUBMITTER);
        User approver1 = createUser(2L, "l1@approval.local", "Approver One", RoleName.APPROVER);
        User approver2 = createUser(3L, "l2@approval.local", "Approver Two", RoleName.APPROVER);
        User adminOnly = createUser(4L, "admin@approval.local", "Admin Only", RoleName.ADMIN);
        Document doc = createDocument(103L, submitter, DocumentStatus.PENDING);

        ApprovalRequest step1 = createApprovalRequest(207L, doc, approver1, 1, ApprovalRequestStatus.PENDING);
        ApprovalRequest step2 = createApprovalRequest(208L, doc, approver2, 2, ApprovalRequestStatus.WAITING);

        when(reqRepo.findByIdForUpdate(207L)).thenReturn(Optional.of(step1));
        when(reqRepo.findByIdForUpdate(208L)).thenReturn(Optional.of(step2));
        when(docRepo.findByIdForUpdate(103L)).thenReturn(Optional.of(doc));
        lenient().when(reqRepo.findByDocumentIdForUpdate(103L)).thenReturn(List.of(step1, step2));

        // Admin-only user cannot approve L1 task
        when(currentUserService.requireActiveCurrentUser()).thenReturn(adminOnly);
        assertThatThrownBy(() -> workflowService.approveTask(207L, new ApprovalDecisionRequest("Admin override")))
            .isInstanceOf(ForbiddenOperationException.class);

        // Unassigned approver2 cannot approve L1 task
        when(currentUserService.requireActiveCurrentUser()).thenReturn(approver2);
        assertThatThrownBy(() -> workflowService.approveTask(207L, new ApprovalDecisionRequest("Wrong task")))
            .isInstanceOf(ForbiddenOperationException.class);

        // Approver2 cannot skip Level 1 while Level 2 is WAITING / Level 1 is PENDING
        assertThatThrownBy(() -> workflowService.approveTask(208L, new ApprovalDecisionRequest("Skip L1")))
            .isInstanceOf(ConflictException.class);

        verify(docRepo, never()).saveAndFlush(any());
    }

    @Test
    void approveAndReject_blockApproverWithMustChangePasswordTrue() {
        User submitter = createUser(1L, "sub@approval.local", "Submitter", RoleName.SUBMITTER);
        User approver1 = createUser(2L, "l1@approval.local", "Approver One", RoleName.APPROVER);
        approver1.setMustChangePassword(true);
        Document doc = createDocument(104L, submitter, DocumentStatus.PENDING);
        ApprovalRequest step1 = createApprovalRequest(209L, doc, approver1, 1, ApprovalRequestStatus.PENDING);

        when(currentUserService.requireActiveCurrentUser()).thenReturn(approver1);
        when(reqRepo.findByIdForUpdate(209L)).thenReturn(Optional.of(step1));
        when(docRepo.findByIdForUpdate(104L)).thenReturn(Optional.of(doc));
        when(reqRepo.findByDocumentIdForUpdate(104L)).thenReturn(List.of(step1));

        assertThatThrownBy(() -> workflowService.approveTask(209L, new ApprovalDecisionRequest("Before rotation")))
            .isInstanceOf(ForbiddenOperationException.class)
            .hasMessageContaining("change your initial password");

        assertThatThrownBy(() -> workflowService.rejectTask(209L, new ApprovalDecisionRequest("Before rotation")))
            .isInstanceOf(ForbiddenOperationException.class)
            .hasMessageContaining("change your initial password");

        verify(docRepo, never()).saveAndFlush(any());
    }

    private User createUser(Long id, String email, String fullName, RoleName roleName) {
        User user = new User();
        user.setId(id);
        user.setEmail(email);
        user.setFullName(fullName);
        user.setPasswordHash("hashed");
        user.setActive(true);
        Role role = new Role(roleName);
        role.setId((long) roleName.ordinal() + 1);
        user.addRole(role);
        return user;
    }

    private Document createDocument(Long id, User submitter, DocumentStatus status) {
        DocumentType docType = new DocumentType();
        docType.setId(1L);
        docType.setCode("INVOICE");
        docType.setName("Invoice");
        docType.setActive(true);

        Document doc = new Document();
        doc.setId(id);
        doc.setTitle("Unit Test Document");
        doc.setDescription("Unit test payload");
        doc.setDocumentType(docType);
        doc.setSubmittedBy(submitter);
        doc.setOriginalFilename("doc.pdf");
        doc.setStoredFilename("uuid-doc.pdf");
        doc.setStoragePath("uuid-doc.pdf");
        doc.setMimeType(FileStorageService.MIME_PDF);
        doc.setFileSize(28L);
        doc.setStatus(status);
        return doc;
    }

    private ApprovalRequest createApprovalRequest(
            Long id, Document doc, User approver, int stepOrder, ApprovalRequestStatus status) {
        ApprovalRequest req = new ApprovalRequest();
        req.setId(id);
        req.setDocument(doc);
        req.setApprover(approver);
        req.setStepOrder(stepOrder);
        req.setStatus(status);
        return req;
    }

    private byte[] createMinimalValidDocxBytes() throws Exception {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(baos)) {
            zos.putNextEntry(new ZipEntry("[Content_Types].xml"));
            zos.write("<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\"/>".getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();

            zos.putNextEntry(new ZipEntry("word/document.xml"));
            zos.write("<w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\"/>".getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
        }
        return baos.toByteArray();
    }
}
