package com.approval;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.approval.config.AdminBootstrapRunner;
import com.approval.repository.ApprovalHistoryRepository;
import com.approval.repository.ApprovalRequestRepository;
import com.approval.repository.DocumentRepository;
import com.approval.repository.NotificationRepository;
import com.approval.repository.UserRepository;
import com.approval.repository.WorkflowStepRepository;
import com.approval.service.FileStorageService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class EndToEndApplicationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private AdminBootstrapRunner adminBootstrapRunner;

    @Autowired
    private NotificationRepository notificationRepository;

    @Autowired
    private ApprovalHistoryRepository approvalHistoryRepository;

    @Autowired
    private ApprovalRequestRepository approvalRequestRepository;

    @Autowired
    private DocumentRepository documentRepository;

    @Autowired
    private WorkflowStepRepository workflowStepRepository;

    @Autowired
    private UserRepository userRepository;

    private String adminToken;
    private Long inv1Id;
    private Long inv2Id;
    private Long pr1Id;
    private Long pr2Id;
    private String inv1Token;
    private String inv2Token;
    private String pr1Token;
    private String pr2Token;
    private Long invoiceTypeId;
    private Long purchaseTypeId;

    @BeforeEach
    void setUpCleanDatabase() {
        cleanTables();
    }

    @AfterEach
    void tearDownCleanDatabase() {
        cleanTables();
    }

    private void cleanTables() {
        notificationRepository.deleteAllInBatch();
        approvalHistoryRepository.deleteAllInBatch();
        approvalRequestRepository.deleteAllInBatch();
        documentRepository.deleteAllInBatch();
        workflowStepRepository.deleteAllInBatch();
        userRepository.deleteAllInBatch();
    }

    private void bootstrapAndConfigureFullEnvironment() throws Exception {
        // Step 1: Bootstrap Admin and Admin logs in
        adminBootstrapRunner.bootstrapAdminIfConfigured("e2e.admin@approval.local", "AdminE2E123!", "E2E Admin");
        MvcResult adminLogin = mockMvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "email": "e2e.admin@approval.local",
                      "password": "AdminE2E123!"
                    }
                    """))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.user.roles[0]").value("ADMIN"))
            .andReturn();
        adminToken = readJson(adminLogin).get("accessToken").asText();

        // Step 2: Admin creates four unique approvers (first one with mustChangePassword=true to verify first-login password change)
        inv1Id = createApprover("Invoice Approver 1", "inv1@e2e.local", "InitPass123!", true);
        inv2Id = createApprover("Invoice Approver 2", "inv2@e2e.local", "InitPass123!", false);
        pr1Id = createApprover("Purchase Approver 1", "pr1@e2e.local", "InitPass123!", false);
        pr2Id = createApprover("Purchase Approver 2", "pr2@e2e.local", "InitPass123!", false);

        Set<Long> uniqueIds = new HashSet<>(List.of(inv1Id, inv2Id, pr1Id, pr2Id));
        assertThat(uniqueIds).hasSize(4);

        MvcResult approversRes = mockMvc.perform(get("/api/admin/approvers")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
            .andExpect(status().isOk())
            .andReturn();
        assertThat(approversRes.getResponse().getContentAsString()).doesNotContain("InitPass123!");
        assertThat(readJson(approversRes).size()).isEqualTo(4);

        // Verify first-login password change for inv1
        MvcResult inv1FirstLogin = mockMvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"email": "inv1@e2e.local", "password": "InitPass123!"}
                    """))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.user.mustChangePassword").value(true))
            .andReturn();
        String tempToken = readJson(inv1FirstLogin).get("accessToken").asText();

        mockMvc.perform(post("/api/auth/change-password")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + tempToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"currentPassword": "InitPass123!", "newPassword": "RotatedPass123!"}
                    """))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.mustChangePassword").value(false));

        inv1Token = login("inv1@e2e.local", "RotatedPass123!");
        inv2Token = login("inv2@e2e.local", "InitPass123!");
        pr1Token = login("pr1@e2e.local", "InitPass123!");
        pr2Token = login("pr2@e2e.local", "InitPass123!");

        // Steps 3 & 4: Configure INVOICE (inv1 -> inv2) and PURCHASE_REQUEST (pr1 -> pr2)
        Map<String, Long> typeIds = fetchDocumentTypeIds();
        invoiceTypeId = typeIds.get("INVOICE");
        purchaseTypeId = typeIds.get("PURCHASE_REQUEST");
        assertThat(invoiceTypeId).isNotNull();
        assertThat(purchaseTypeId).isNotNull();

        mockMvc.perform(put("/api/admin/document-types/" + invoiceTypeId + "/workflow")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"approver1Id\": " + inv1Id + ", \"approver2Id\": " + inv2Id + "}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.documentTypeCode").value("INVOICE"))
            .andExpect(jsonPath("$.steps[0].approverEmail").value("inv1@e2e.local"))
            .andExpect(jsonPath("$.steps[1].approverEmail").value("inv2@e2e.local"));

        mockMvc.perform(put("/api/admin/document-types/" + purchaseTypeId + "/workflow")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"approver1Id\": " + pr1Id + ", \"approver2Id\": " + pr2Id + "}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.documentTypeCode").value("PURCHASE_REQUEST"))
            .andExpect(jsonPath("$.steps[0].approverEmail").value("pr1@e2e.local"))
            .andExpect(jsonPath("$.steps[1].approverEmail").value("pr2@e2e.local"));
    }

    @Test
    void happyPath_invoiceAndPurchaseRequestFullTwelveStepWorkflow() throws Exception {
        bootstrapAndConfigureFullEnvironment();

        // Step 5: New submitter registers
        MvcResult regRes = mockMvc.perform(post("/api/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "fullName": "E2E Submitter",
                      "email": "e2e.submitter@approval.local",
                      "password": "Submitter123!"
                    }
                    """))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.user.roles[0]").value("SUBMITTER"))
            .andReturn();
        assertThat(readJson(regRes).get("user").get("roles").size()).isEqualTo(1);

        // Step 6: Submitter logs in and submits an INVOICE (multipart PDF)
        String submitterToken = login("e2e.submitter@approval.local", "Submitter123!");
        byte[] invoicePdf = "%PDF-1.4\n%E2E Invoice Document\n%%EOF\n".getBytes(StandardCharsets.UTF_8);
        Long invoiceDocId = submitMultipartDocument(
            submitterToken,
            "Q4 Vendor Invoice #E2E-101",
            "INVOICE",
            "Server infrastructure renewal",
            "invoice-101.pdf",
            FileStorageService.MIME_PDF,
            invoicePdf
        );

        // Step 7: Only Invoice Approver 1 receives actionable pending task
        Long invL1TaskId = assertSinglePendingTask(inv1Token, invoiceDocId, 1);
        assertZeroPendingTasks(inv2Token);
        assertZeroPendingTasks(pr1Token);
        assertZeroPendingTasks(pr2Token);

        // Step 8: Invoice Approver 1 inspects, downloads attachment, and approves
        mockMvc.perform(get("/api/approvals/" + invL1TaskId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + inv1Token))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.stepOrder").value(1))
            .andExpect(jsonPath("$.document.id").value(invoiceDocId));

        MvcResult dlInv = mockMvc.perform(get("/api/documents/" + invoiceDocId + "/download")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + inv1Token))
            .andExpect(status().isOk())
            .andReturn();
        assertThat(dlInv.getResponse().getContentAsByteArray()).isEqualTo(invoicePdf);

        mockMvc.perform(post("/api/approvals/" + invL1TaskId + "/approve")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + inv1Token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"comments\": \"Line items match PO\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("IN_REVIEW"));

        // Step 9: Invoice Approver 2 receives Level 2 task; Invoice Approver 1 now has 0 pending
        assertZeroPendingTasks(inv1Token);
        Long invL2TaskId = assertSinglePendingTask(inv2Token, invoiceDocId, 2);

        // Step 10: Invoice Approver 2 approves -> document becomes APPROVED
        mockMvc.perform(post("/api/approvals/" + invL2TaskId + "/approve")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + inv2Token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"comments\": \"Budget sign-off approved\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("APPROVED"));

        // Step 11: Submitter sees APPROVED, full history, and DOCUMENT_APPROVED notification
        mockMvc.perform(get("/api/documents/" + invoiceDocId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + submitterToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("APPROVED"))
            .andExpect(jsonPath("$.approvalRequests[0].status").value("APPROVED"))
            .andExpect(jsonPath("$.approvalRequests[1].status").value("APPROVED"))
            .andExpect(jsonPath("$.history.length()").value(3));

        mockMvc.perform(get("/api/documents/" + invoiceDocId + "/history")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + submitterToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].action").value("SUBMITTED"))
            .andExpect(jsonPath("$[1].action").value("APPROVED"))
            .andExpect(jsonPath("$[2].action").value("APPROVED"));

        mockMvc.perform(get("/api/notifications")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + submitterToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.unreadCount").value(1))
            .andExpect(jsonPath("$.notifications[0].type").value("DOCUMENT_APPROVED"));

        // Step 12: Repeat complete flow for PURCHASE_REQUEST (multipart DOCX) with its own approvers
        byte[] prDocx = createMinimalValidDocxBytes();
        Long prDocId = submitMultipartDocument(
            submitterToken,
            "Engineering Laptop Procurement #E2E-202",
            "PURCHASE_REQUEST",
            "Hardware request for Q4",
            "laptop-pr.docx",
            FileStorageService.MIME_DOCX,
            prDocx
        );

        Long prL1TaskId = assertSinglePendingTask(pr1Token, prDocId, 1);
        assertZeroPendingTasks(pr2Token);
        assertZeroPendingTasks(inv1Token);
        assertZeroPendingTasks(inv2Token);

        mockMvc.perform(post("/api/approvals/" + prL1TaskId + "/approve")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + pr1Token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"comments\": \"Specs confirmed\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("IN_REVIEW"));

        assertZeroPendingTasks(pr1Token);
        Long prL2TaskId = assertSinglePendingTask(pr2Token, prDocId, 2);

        mockMvc.perform(post("/api/approvals/" + prL2TaskId + "/approve")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + pr2Token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"comments\": \"Procurement authorized\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("APPROVED"));

        mockMvc.perform(get("/api/documents/" + prDocId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + submitterToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("APPROVED"))
            .andExpect(jsonPath("$.history.length()").value(3));
    }

    @Test
    void rejectionFlow_bothLevelsForInvoiceAndPurchaseRequest() throws Exception {
        bootstrapAndConfigureFullEnvironment();
        String submitterToken = registerSubmitter("rej.submitter@approval.local", "Rej Submitter", "Submitter123!");
        byte[] pdf = "%PDF-1.4\n%Rejection test\n%%EOF\n".getBytes(StandardCharsets.UTF_8);

        // 1. INVOICE Level 1 Rejection
        Long invDocL1 = submitMultipartDocument(
            submitterToken, "Inv L1 Rej", "INVOICE", "L1 reject test", "inv1.pdf", FileStorageService.MIME_PDF, pdf
        );
        Long invL1Task = assertSinglePendingTask(inv1Token, invDocL1, 1);

        // Missing rejection comment must return 400
        mockMvc.perform(post("/api/approvals/" + invL1Task + "/reject")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + inv1Token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"comments\": \"   \"}"))
            .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/approvals/" + invL1Task + "/reject")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + inv1Token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"comments\": \"Missing tax breakdown\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("REJECTED"))
            .andExpect(jsonPath("$.approvalRequests[0].status").value("REJECTED"))
            .andExpect(jsonPath("$.approvalRequests[1].status").value("CANCELLED"));
        assertZeroPendingTasks(inv2Token);

        // 2. INVOICE Level 2 Rejection
        Long invDocL2 = submitMultipartDocument(
            submitterToken, "Inv L2 Rej", "INVOICE", "L2 reject test", "inv2.pdf", FileStorageService.MIME_PDF, pdf
        );
        Long inv2L1Task = assertSinglePendingTask(inv1Token, invDocL2, 1);
        mockMvc.perform(post("/api/approvals/" + inv2L1Task + "/approve")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + inv1Token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"comments\": \"L1 ok\"}"))
            .andExpect(status().isOk());

        Long inv2L2Task = assertSinglePendingTask(inv2Token, invDocL2, 2);
        mockMvc.perform(post("/api/approvals/" + inv2L2Task + "/reject")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + inv2Token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"comments\": \"Over annual cap\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("REJECTED"))
            .andExpect(jsonPath("$.approvalRequests[0].status").value("APPROVED"))
            .andExpect(jsonPath("$.approvalRequests[1].status").value("REJECTED"));

        // 3. PURCHASE_REQUEST Level 1 Rejection
        Long prDocL1 = submitMultipartDocument(
            submitterToken, "PR L1 Rej", "PURCHASE_REQUEST", "L1 reject PR", "pr1.pdf", FileStorageService.MIME_PDF, pdf
        );
        Long prL1Task = assertSinglePendingTask(pr1Token, prDocL1, 1);
        mockMvc.perform(post("/api/approvals/" + prL1Task + "/reject")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + pr1Token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"comments\": \"Incomplete vendor quote\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("REJECTED"))
            .andExpect(jsonPath("$.approvalRequests[1].status").value("CANCELLED"));
        assertZeroPendingTasks(pr2Token);

        // 4. PURCHASE_REQUEST Level 2 Rejection
        Long prDocL2 = submitMultipartDocument(
            submitterToken, "PR L2 Rej", "PURCHASE_REQUEST", "L2 reject PR", "pr2.pdf", FileStorageService.MIME_PDF, pdf
        );
        Long pr2L1Task = assertSinglePendingTask(pr1Token, prDocL2, 1);
        mockMvc.perform(post("/api/approvals/" + pr2L1Task + "/approve")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + pr1Token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"comments\": \"L1 ok\"}"))
            .andExpect(status().isOk());

        Long pr2L2Task = assertSinglePendingTask(pr2Token, prDocL2, 2);
        mockMvc.perform(post("/api/approvals/" + pr2L2Task + "/reject")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + pr2Token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"comments\": \"Deferred to next quarter\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("REJECTED"))
            .andExpect(jsonPath("$.approvalRequests[1].status").value("REJECTED"));
    }

    @Test
    void securityAndConcurrencyControls_allNineRequirementsEnforced() throws Exception {
        bootstrapAndConfigureFullEnvironment();

        // 1. Public user cannot create ADMIN or APPROVER even when tampering with payload
        MvcResult tamperedSignup = mockMvc.perform(post("/api/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "fullName": "Sub One",
                      "email": "sub1@e2e.local",
                      "password": "Submitter123!",
                      "role": "ADMIN",
                      "roles": ["ADMIN", "APPROVER"]
                    }
                    """))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.user.roles[0]").value("SUBMITTER"))
            .andReturn();
        JsonNode sub1Json = readJson(tamperedSignup);
        assertThat(sub1Json.get("user").get("roles").size()).isEqualTo(1);
        String sub1Token = sub1Json.get("accessToken").asText();
        Long sub1UserId = sub1Json.get("user").get("id").asLong();

        mockMvc.perform(get("/api/admin/dashboard")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + sub1Token))
            .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/admin/approvers")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + sub1Token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"fullName": "Rogue", "email": "rogue@e2e.local", "password": "Password123!"}
                    """))
            .andExpect(status().isForbidden());

        String sub2Token = registerSubmitter("sub2@e2e.local", "Sub Two", "Submitter123!");

        byte[] pdf = "%PDF-1.4\n%Security doc\n%%EOF\n".getBytes(StandardCharsets.UTF_8);
        Long docId = submitMultipartDocument(
            sub1Token, "Confidential Invoice", "INVOICE", "Private doc", "secret.pdf", FileStorageService.MIME_PDF, pdf
        );

        MvcResult docDetail = mockMvc.perform(get("/api/documents/" + docId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + sub1Token))
            .andExpect(status().isOk())
            .andReturn();
        JsonNode docNode = readJson(docDetail);
        Long l1TaskId = docNode.get("approvalRequests").get(0).get("id").asLong();
        Long l2TaskId = docNode.get("approvalRequests").get(1).get("id").asLong();

        // 2. Submitter B cannot access Submitter A's document or history
        mockMvc.perform(get("/api/documents/" + docId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + sub2Token))
            .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/documents/" + docId + "/history")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + sub2Token))
            .andExpect(status().isForbidden());

        // 3. Approver cannot access or act on another approver's task
        mockMvc.perform(get("/api/approvals/" + l1TaskId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + pr1Token))
            .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/approvals/" + l1TaskId + "/approve")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + pr1Token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"comments\": \"Cross-queue hijack\"}"))
            .andExpect(status().isForbidden());

        // 4. Approver cannot skip Level 1
        mockMvc.perform(get("/api/approvals/" + l2TaskId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + inv2Token))
            .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/approvals/" + l2TaskId + "/approve")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + inv2Token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"comments\": \"Skip L1\"}"))
            .andExpect(status().isConflict());

        // 5. Admin cannot approve merely by having ADMIN role
        mockMvc.perform(post("/api/approvals/" + l1TaskId + "/approve")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"comments\": \"Admin bypass\"}"))
            .andExpect(status().isForbidden());

        // 6. Unauthorized file download is blocked
        mockMvc.perform(get("/api/documents/" + docId + "/download")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + sub2Token))
            .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/documents/" + docId + "/download")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + pr1Token))
            .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/documents/" + docId + "/download")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + inv2Token))
            .andExpect(status().isForbidden());

        // 7. Invalid uploads are rejected (.exe, spoofed PDF signature, path traversal)
        mockMvc.perform(multipart("/api/documents")
                .file(new MockMultipartFile("file", "bad.exe", "application/octet-stream", "MZ".getBytes(StandardCharsets.UTF_8)))
                .param("title", "Bad Exe")
                .param("documentTypeCode", "INVOICE")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + sub1Token))
            .andExpect(status().isBadRequest());

        mockMvc.perform(multipart("/api/documents")
                .file(new MockMultipartFile("file", "spoof.pdf", FileStorageService.MIME_PDF, "NOT_PDF".getBytes(StandardCharsets.UTF_8)))
                .param("title", "Spoofed Pdf")
                .param("documentTypeCode", "INVOICE")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + sub1Token))
            .andExpect(status().isBadRequest());

        mockMvc.perform(multipart("/api/documents")
                .file(new MockMultipartFile("file", "../../evil.pdf", FileStorageService.MIME_PDF, pdf))
                .param("title", "Traversal Pdf")
                .param("documentTypeCode", "INVOICE")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + sub1Token))
            .andExpect(status().isBadRequest());

        // 8. Inactive users cannot act (using existing token OR re-logging in)
        mockMvc.perform(patch("/api/admin/users/" + sub1UserId + "/status")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"active\": false}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.active").value(false));

        mockMvc.perform(get("/api/documents/my")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + sub1Token))
            .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\": \"sub1@e2e.local\", \"password\": \"Submitter123!\"}"))
            .andExpect(status().isUnauthorized());

        // 8b. Admin cannot deactivate their own account; approver with mustChangePassword=true cannot approve until password is changed
        Long adminUserId = readJson(mockMvc.perform(get("/api/auth/me")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
            .andExpect(status().isOk())
            .andReturn()).get("id").asLong();
        mockMvc.perform(patch("/api/admin/users/" + adminUserId + "/status")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"active\": false}"))
            .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/admin/approvers/" + inv1Id + "/reset-password")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"newTemporaryPassword\": \"TempReset123!\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.mustChangePassword").value(true));

        String inv1PendingRotationToken = login("inv1@e2e.local", "TempReset123!");
        mockMvc.perform(post("/api/approvals/" + l1TaskId + "/approve")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + inv1PendingRotationToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"comments\": \"Blocked before password change\"}"))
            .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/auth/change-password")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + inv1PendingRotationToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"currentPassword\": \"TempReset123!\", \"newPassword\": \"RotatedPass123!\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.mustChangePassword").value(false));
        inv1Token = login("inv1@e2e.local", "RotatedPass123!");

        // 9. Concurrent and duplicate approval cannot succeed twice
        int threads = 5;
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        CountDownLatch startLatch = new CountDownLatch(1);
        List<Future<Integer>> futures = new ArrayList<>();

        for (int i = 0; i < threads; i++) {
            final int attempt = i;
            Callable<Integer> call = () -> {
                startLatch.await(5, TimeUnit.SECONDS);
                return mockMvc.perform(post("/api/approvals/" + l1TaskId + "/approve")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + inv1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"comments\": \"Concurrent attempt " + attempt + "\"}"))
                    .andReturn()
                    .getResponse()
                    .getStatus();
            };
            futures.add(executor.submit(call));
        }
        startLatch.countDown();

        List<Integer> statuses = new ArrayList<>();
        for (Future<Integer> future : futures) {
            statuses.add(future.get(15, TimeUnit.SECONDS));
        }
        executor.shutdownNow();

        assertThat(statuses.stream().filter(s -> s == 200).count()).isEqualTo(1L);
        assertThat(statuses.stream().filter(s -> s == 409).count()).isEqualTo(threads - 1L);

        // Sequential duplicate also rejected with 409
        mockMvc.perform(post("/api/approvals/" + l1TaskId + "/approve")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + inv1Token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"comments\": \"Duplicate sequential\"}"))
            .andExpect(status().isConflict());
    }

    private Long createApprover(String fullName, String email, String password, boolean mustChangePassword)
            throws Exception {
        String body = """
            {
              "fullName": "%s",
              "email": "%s",
              "password": "%s",
              "mustChangePassword": %s
            }
            """.formatted(fullName, email, password, mustChangePassword);

        MvcResult result = mockMvc.perform(post("/api/admin/approvers")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
            .andExpect(status().isCreated())
            .andReturn();
        return readJson(result).get("id").asLong();
    }

    private String registerSubmitter(String email, String fullName, String password) throws Exception {
        String body = """
            {"fullName": "%s", "email": "%s", "password": "%s"}
            """.formatted(fullName, email, password);
        MvcResult result = mockMvc.perform(post("/api/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
            .andExpect(status().isCreated())
            .andReturn();
        return readJson(result).get("accessToken").asText();
    }

    private String login(String email, String password) throws Exception {
        String body = """
            {"email": "%s", "password": "%s"}
            """.formatted(email, password);
        MvcResult result = mockMvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
            .andExpect(status().isOk())
            .andReturn();
        return readJson(result).get("accessToken").asText();
    }

    private Map<String, Long> fetchDocumentTypeIds() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/admin/document-types")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
            .andExpect(status().isOk())
            .andReturn();
        Map<String, Long> map = new HashMap<>();
        for (JsonNode node : readJson(result)) {
            map.put(node.get("code").asText(), node.get("id").asLong());
        }
        return map;
    }

    private Long submitMultipartDocument(
            String token,
            String title,
            String docTypeCode,
            String description,
            String filename,
            String mimeType,
            byte[] content) throws Exception {
        MockMultipartFile filePart = new MockMultipartFile("file", filename, mimeType, content);
        MvcResult result = mockMvc.perform(multipart("/api/documents")
                .file(filePart)
                .param("title", title)
                .param("documentTypeCode", docTypeCode)
                .param("description", description)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
            .andExpect(status().isCreated())
            .andReturn();
        return readJson(result).get("id").asLong();
    }

    private Long assertSinglePendingTask(String token, Long expectedDocId, int expectedStepOrder) throws Exception {
        MvcResult result = mockMvc.perform(get("/api/approvals/pending")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(1))
            .andReturn();
        JsonNode task = readJson(result).get("content").get(0);
        assertThat(task.get("documentId").asLong()).isEqualTo(expectedDocId);
        assertThat(task.get("stepOrder").asInt()).isEqualTo(expectedStepOrder);
        return task.get("id").asLong();
    }

    private void assertZeroPendingTasks(String token) throws Exception {
        mockMvc.perform(get("/api/approvals/pending")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(0));
    }

    private JsonNode readJson(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString());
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
