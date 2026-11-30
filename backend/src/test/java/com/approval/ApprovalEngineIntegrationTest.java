package com.approval;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.approval.config.AdminBootstrapRunner;
import com.approval.repository.ApprovalHistoryRepository;
import com.approval.repository.ApprovalRequestRepository;
import com.approval.repository.DocumentRepository;
import com.approval.repository.NotificationRepository;
import com.approval.repository.UserRepository;
import com.approval.repository.WorkflowStepRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ApprovalEngineIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private AdminBootstrapRunner adminBootstrapRunner;

    @Autowired
    private ApprovalHistoryRepository approvalHistoryRepository;

    @Autowired
    private NotificationRepository notificationRepository;

    @Autowired
    private ApprovalRequestRepository approvalRequestRepository;

    @Autowired
    private DocumentRepository documentRepository;

    @Autowired
    private WorkflowStepRepository workflowStepRepository;

    @Autowired
    private UserRepository userRepository;

    private String adminToken;
    private String submitterToken;
    private String invoiceApprover1Token;
    private String invoiceApprover2Token;
    private String purchaseApprover1Token;
    private String purchaseApprover2Token;

    @BeforeEach
    void setUp() throws Exception {
        cleanTables();

        adminBootstrapRunner.bootstrapAdminIfConfigured(
            "engine.admin@approval.local",
            "AdminEngine123!",
            "Engine Admin"
        );
        adminBootstrapRunner.bootstrapDemoApproversIfConfigured("DemoEngine123!");

        adminToken = login("engine.admin@approval.local", "AdminEngine123!");
        invoiceApprover1Token = loginAndRotatePassword("invoice.reviewer@approval.com", "DemoEngine123!", "RotatedEngine123!");
        invoiceApprover2Token = loginAndRotatePassword("invoice.manager@approval.com", "DemoEngine123!", "RotatedEngine123!");
        purchaseApprover1Token = loginAndRotatePassword("purchase.reviewer@approval.com", "DemoEngine123!", "RotatedEngine123!");
        purchaseApprover2Token = loginAndRotatePassword("purchase.manager@approval.com", "DemoEngine123!", "RotatedEngine123!");

        MvcResult regRes = mockMvc.perform(post("/api/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "fullName": "Engine Submitter",
                      "email": "engine.submitter@approval.local",
                      "password": "Submitter123!"
                    }
                    """))
            .andExpect(status().isCreated())
            .andReturn();

        submitterToken = objectMapper.readTree(regRes.getResponse().getContentAsString())
            .get("accessToken").asText();
    }

    @AfterEach
    void tearDown() {
        cleanTables();
    }

    private void cleanTables() {
        notificationRepository.deleteAllInBatch();
        approvalHistoryRepository.deleteAllInBatch();
        approvalRequestRepository.deleteAllInBatch();
        documentRepository.deleteAllInBatch();
        workflowStepRepository.deleteAllInBatch();
        userRepository.deleteAll();
    }

    @Test
    void invoiceLevel1ApproveThenLevel2ApproveCompletesWorkflowAndWritesHistory() throws Exception {
        JsonNode doc = createDocument("INVOICE", "Q4 AWS Invoice");
        Long l1Id = doc.get("approvalRequests").get(0).get("id").asLong();
        Long l2Id = doc.get("approvalRequests").get(1).get("id").asLong();

        // Level 1 approve with optional omitted comment -> IN_REVIEW, Level 2 -> PENDING
        mockMvc.perform(post("/api/approvals/" + l1Id + "/approve")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + invoiceApprover1Token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("IN_REVIEW"))
            .andExpect(jsonPath("$.approvalRequests[0].status").value("APPROVED"))
            .andExpect(jsonPath("$.approvalRequests[1].status").value("PENDING"))
            .andExpect(jsonPath("$.history.length()").value(2))
            .andExpect(jsonPath("$.history[1].action").value("APPROVED"))
            .andExpect(jsonPath("$.history[1].stepOrder").value(1));

        // Level 2 approve with comment -> APPROVED
        mockMvc.perform(post("/api/approvals/" + l2Id + "/approve")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + invoiceApprover2Token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"comments\":\"Final invoice sign-off\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("APPROVED"))
            .andExpect(jsonPath("$.approvalRequests[0].status").value("APPROVED"))
            .andExpect(jsonPath("$.approvalRequests[1].status").value("APPROVED"))
            .andExpect(jsonPath("$.approvalRequests[1].comments").value("Final invoice sign-off"))
            .andExpect(jsonPath("$.history.length()").value(3))
            .andExpect(jsonPath("$.history[2].action").value("APPROVED"))
            .andExpect(jsonPath("$.history[2].stepOrder").value(2));
    }

    @Test
    void purchaseRequestLevel1ApproveThenLevel2ApproveCompletesWorkflow() throws Exception {
        JsonNode doc = createDocument("PURCHASE_REQUEST", "New Test Servers PR");
        Long l1Id = doc.get("approvalRequests").get(0).get("id").asLong();
        Long l2Id = doc.get("approvalRequests").get(1).get("id").asLong();

        mockMvc.perform(post("/api/approvals/" + l1Id + "/approve")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + purchaseApprover1Token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"comments\":\"PR Level 1 approved\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("IN_REVIEW"))
            .andExpect(jsonPath("$.approvalRequests[0].status").value("APPROVED"))
            .andExpect(jsonPath("$.approvalRequests[1].status").value("PENDING"));

        mockMvc.perform(post("/api/approvals/" + l2Id + "/approve")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + purchaseApprover2Token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"comments\":\"PR Level 2 approved\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("APPROVED"))
            .andExpect(jsonPath("$.approvalRequests[1].status").value("APPROVED"))
            .andExpect(jsonPath("$.history.length()").value(3));
    }

    @Test
    void rejectionAtLevel1ForBothDocumentTypesCancelsLevel2AndPreventsFurtherAction() throws Exception {
        // 1. INVOICE Level 1 Rejection
        JsonNode invDoc = createDocument("INVOICE", "Disputed Vendor Invoice");
        Long invL1Id = invDoc.get("approvalRequests").get(0).get("id").asLong();
        Long invL2Id = invDoc.get("approvalRequests").get(1).get("id").asLong();

        mockMvc.perform(post("/api/approvals/" + invL1Id + "/reject")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + invoiceApprover1Token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"comments\":\"Incorrect tax calculation\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("REJECTED"))
            .andExpect(jsonPath("$.approvalRequests[0].status").value("REJECTED"))
            .andExpect(jsonPath("$.approvalRequests[0].comments").value("Incorrect tax calculation"))
            .andExpect(jsonPath("$.approvalRequests[1].status").value("CANCELLED"))
            .andExpect(jsonPath("$.history.length()").value(3))
            .andExpect(jsonPath("$.history[1].action").value("REJECTED"))
            .andExpect(jsonPath("$.history[2].action").value("CANCELLED"));

        // Level 2 task can never become actionable -> 409 Conflict
        mockMvc.perform(post("/api/approvals/" + invL2Id + "/approve")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + invoiceApprover2Token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"comments\":\"Trying to approve cancelled task\"}"))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.status").value(409));

        // 2. PURCHASE_REQUEST Level 1 Rejection
        JsonNode prDoc = createDocument("PURCHASE_REQUEST", "Unbudgeted Hardware PR");
        Long prL1Id = prDoc.get("approvalRequests").get(0).get("id").asLong();
        Long prL2Id = prDoc.get("approvalRequests").get(1).get("id").asLong();

        mockMvc.perform(post("/api/approvals/" + prL1Id + "/reject")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + purchaseApprover1Token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"comments\":\"No Q4 budget allocation\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("REJECTED"))
            .andExpect(jsonPath("$.approvalRequests[0].status").value("REJECTED"))
            .andExpect(jsonPath("$.approvalRequests[1].status").value("CANCELLED"));

        mockMvc.perform(post("/api/approvals/" + prL2Id + "/reject")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + purchaseApprover2Token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"comments\":\"Trying to reject cancelled task\"}"))
            .andExpect(status().isConflict());
    }

    @Test
    void rejectionAtLevel2ForBothDocumentTypesMarksDocumentRejected() throws Exception {
        // 1. INVOICE Level 2 Rejection
        JsonNode invDoc = createDocument("INVOICE", "Level 2 Rejected Invoice");
        Long invL1Id = invDoc.get("approvalRequests").get(0).get("id").asLong();
        Long invL2Id = invDoc.get("approvalRequests").get(1).get("id").asLong();

        mockMvc.perform(post("/api/approvals/" + invL1Id + "/approve")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + invoiceApprover1Token))
            .andExpect(status().isOk());

        mockMvc.perform(post("/api/approvals/" + invL2Id + "/reject")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + invoiceApprover2Token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"comments\":\"Missing PO reference number\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("REJECTED"))
            .andExpect(jsonPath("$.approvalRequests[0].status").value("APPROVED"))
            .andExpect(jsonPath("$.approvalRequests[1].status").value("REJECTED"))
            .andExpect(jsonPath("$.approvalRequests[1].comments").value("Missing PO reference number"))
            .andExpect(jsonPath("$.history.length()").value(3))
            .andExpect(jsonPath("$.history[2].action").value("REJECTED"));

        // 2. PURCHASE_REQUEST Level 2 Rejection
        JsonNode prDoc = createDocument("PURCHASE_REQUEST", "Level 2 Rejected PR");
        Long prL1Id = prDoc.get("approvalRequests").get(0).get("id").asLong();
        Long prL2Id = prDoc.get("approvalRequests").get(1).get("id").asLong();

        mockMvc.perform(post("/api/approvals/" + prL1Id + "/approve")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + purchaseApprover1Token))
            .andExpect(status().isOk());

        mockMvc.perform(post("/api/approvals/" + prL2Id + "/reject")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + purchaseApprover2Token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"comments\":\"Vendor security review incomplete\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("REJECTED"))
            .andExpect(jsonPath("$.approvalRequests[0].status").value("APPROVED"))
            .andExpect(jsonPath("$.approvalRequests[1].status").value("REJECTED"));
    }

    @Test
    void wrongApproverReceives403Forbidden() throws Exception {
        JsonNode invDoc = createDocument("INVOICE", "Wrong Approver Test Invoice");
        Long invL1Id = invDoc.get("approvalRequests").get(0).get("id").asLong();

        // Purchase Approver 1 attempts to approve Invoice Level 1 -> 403
        mockMvc.perform(post("/api/approvals/" + invL1Id + "/approve")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + purchaseApprover1Token))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.status").value(403));

        // Invoice Approver 2 attempts to approve Invoice Level 1 -> 403
        mockMvc.perform(post("/api/approvals/" + invL1Id + "/approve")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + invoiceApprover2Token))
            .andExpect(status().isForbidden());

        // Admin attempts to approve or reject Invoice Level 1 -> 403
        mockMvc.perform(post("/api/approvals/" + invL1Id + "/approve")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
            .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/approvals/" + invL1Id + "/reject")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"comments\":\"Admin reject\"}"))
            .andExpect(status().isForbidden());
    }

    @Test
    void attemptToSkipLevel1Returns409Conflict() throws Exception {
        JsonNode invDoc = createDocument("INVOICE", "Skip Level 1 Attempt Invoice");
        Long invL2Id = invDoc.get("approvalRequests").get(1).get("id").asLong();

        // Assigned Level 2 approver tries to approve before Level 1 approves -> 409 Conflict
        mockMvc.perform(post("/api/approvals/" + invL2Id + "/approve")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + invoiceApprover2Token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"comments\":\"Trying to skip Level 1\"}"))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.status").value(409));

        // Assigned Level 2 approver tries to reject before Level 1 approves -> 409 Conflict
        mockMvc.perform(post("/api/approvals/" + invL2Id + "/reject")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + invoiceApprover2Token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"comments\":\"Trying to reject Level 2 early\"}"))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.status").value(409));
    }

    @Test
    void duplicateActionsReturn409Conflict() throws Exception {
        JsonNode invDoc = createDocument("INVOICE", "Duplicate Action Invoice");
        Long invL1Id = invDoc.get("approvalRequests").get(0).get("id").asLong();
        Long invL2Id = invDoc.get("approvalRequests").get(1).get("id").asLong();

        // First Level 1 approve succeeds
        mockMvc.perform(post("/api/approvals/" + invL1Id + "/approve")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + invoiceApprover1Token))
            .andExpect(status().isOk());

        // Second Level 1 approve or reject returns 409 Conflict
        mockMvc.perform(post("/api/approvals/" + invL1Id + "/approve")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + invoiceApprover1Token))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.status").value(409));

        mockMvc.perform(post("/api/approvals/" + invL1Id + "/reject")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + invoiceApprover1Token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"comments\":\"Too late to reject\"}"))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.status").value(409));

        // First Level 2 approve succeeds
        mockMvc.perform(post("/api/approvals/" + invL2Id + "/approve")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + invoiceApprover2Token))
            .andExpect(status().isOk());

        // Duplicate Level 2 approve returns 409 Conflict
        mockMvc.perform(post("/api/approvals/" + invL2Id + "/approve")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + invoiceApprover2Token))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.status").value(409));
    }

    @Test
    void missingRejectionCommentReturns400BadRequest() throws Exception {
        JsonNode invDoc = createDocument("INVOICE", "Missing Reject Comment Invoice");
        Long invL1Id = invDoc.get("approvalRequests").get(0).get("id").asLong();

        mockMvc.perform(post("/api/approvals/" + invL1Id + "/reject")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + invoiceApprover1Token))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.status").value(400));

        mockMvc.perform(post("/api/approvals/" + invL1Id + "/reject")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + invoiceApprover1Token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
            .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/approvals/" + invL1Id + "/reject")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + invoiceApprover1Token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"comments\":\"   \"}"))
            .andExpect(status().isBadRequest());
    }

    @Test
    void concurrentDecisionsAllowExactlyOneSuccessAndReturn409ForAllCompetingRequests() throws Exception {
        JsonNode prDoc = createDocument("PURCHASE_REQUEST", "Concurrent Race Condition PR");
        Long docId = prDoc.get("id").asLong();
        Long prL1Id = prDoc.get("approvalRequests").get(0).get("id").asLong();

        int threadCount = 8;
        ExecutorService pool = Executors.newFixedThreadPool(threadCount);
        CountDownLatch readyLatch = new CountDownLatch(threadCount);
        CountDownLatch startGate = new CountDownLatch(1);

        List<Callable<Integer>> tasks = new ArrayList<>();
        for (int i = 0; i < threadCount; i++) {
            final boolean isApprove = (i % 2 == 0);
            tasks.add(() -> {
                readyLatch.countDown();
                startGate.await(5, TimeUnit.SECONDS);
                if (isApprove) {
                    return mockMvc.perform(post("/api/approvals/" + prL1Id + "/approve")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + purchaseApprover1Token)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"comments\":\"Concurrent approve\"}"))
                        .andReturn()
                        .getResponse()
                        .getStatus();
                } else {
                    return mockMvc.perform(post("/api/approvals/" + prL1Id + "/reject")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + purchaseApprover1Token)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"comments\":\"Concurrent reject\"}"))
                        .andReturn()
                        .getResponse()
                        .getStatus();
                }
            });
        }

        List<Future<Integer>> futures = new ArrayList<>();
        for (Callable<Integer> c : tasks) {
            futures.add(pool.submit(c));
        }

        assertThat(readyLatch.await(5, TimeUnit.SECONDS)).isTrue();
        startGate.countDown();

        List<Integer> statusCodes = new ArrayList<>();
        for (Future<Integer> f : futures) {
            statusCodes.add(f.get(15, TimeUnit.SECONDS));
        }
        pool.shutdown();

        long okCount = statusCodes.stream().filter(code -> code == 200).count();
        long conflictCount = statusCodes.stream().filter(code -> code == 409).count();

        assertThat(okCount).isEqualTo(1);
        assertThat(conflictCount).isEqualTo(threadCount - 1);

        // Verify persistent state consistency via GET /api/documents/{docId}
        MvcResult checkDoc = mockMvc.perform(get("/api/documents/" + docId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + submitterToken))
            .andExpect(status().isOk())
            .andReturn();

        JsonNode finalDoc = objectMapper.readTree(checkDoc.getResponse().getContentAsString());
        String finalStatus = finalDoc.get("status").asText();
        assertThat(finalStatus).isIn("IN_REVIEW", "REJECTED");
        if ("IN_REVIEW".equals(finalStatus)) {
            assertThat(finalDoc.get("history")).hasSize(2); // SUBMITTED + 1 APPROVED
        } else {
            assertThat(finalDoc.get("history")).hasSize(3); // SUBMITTED + 1 REJECTED + 1 CANCELLED
        }
    }

    private JsonNode createDocument(String docTypeCode, String title) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/documents")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + submitterToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "title": "%s",
                      "description": "Approval engine test document",
                      "documentTypeCode": "%s",
                      "originalFilename": "engine-doc.pdf"
                    }
                    """.formatted(title, docTypeCode)))
            .andExpect(status().isCreated())
            .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString());
    }

    private String login(String email, String password) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "email": "%s",
                      "password": "%s"
                    }
                    """.formatted(email, password)))
            .andExpect(status().isOk())
            .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).get("accessToken").asText();
    }

    private String loginAndRotatePassword(String email, String initialPassword, String newPassword)
            throws Exception {
        String tempToken = login(email, initialPassword);
        mockMvc.perform(post("/api/auth/change-password")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + tempToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"currentPassword": "%s", "newPassword": "%s"}
                    """.formatted(initialPassword, newPassword)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.mustChangePassword").value(false));
        return login(email, newPassword);
    }
}
