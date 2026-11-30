package com.approval;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.approval.config.AdminBootstrapRunner;
import com.approval.service.FileStorageService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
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
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class ApproverDashboardIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private AdminBootstrapRunner adminBootstrapRunner;

    private String submitterToken;
    private String invoiceApprover1Token;
    private String invoiceApprover2Token;
    private String purchaseApprover1Token;
    private String purchaseApprover2Token;

    @BeforeEach
    void setUp() throws Exception {
        adminBootstrapRunner.bootstrapAdminIfConfigured(
            "appdash.admin@approval.local",
            "AdminPass123!",
            "Approver Dash Admin"
        );
        adminBootstrapRunner.bootstrapDemoApproversIfConfigured("DemoApprover123!");

        MvcResult subRes = mockMvc.perform(post("/api/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "fullName": "Portal Submitter",
                      "email": "portal.sub@approval.local",
                      "password": "SubmitterPass123!"
                    }
                    """))
            .andExpect(status().isCreated())
            .andReturn();
        submitterToken = objectMapper.readTree(subRes.getResponse().getContentAsString())
            .get("accessToken").asText();

        invoiceApprover1Token = loginAndRotatePassword("invoice.reviewer@approval.com", "DemoApprover123!", "RotatedDash123!");
        invoiceApprover2Token = loginAndRotatePassword("invoice.manager@approval.com", "DemoApprover123!", "RotatedDash123!");
        purchaseApprover1Token = loginAndRotatePassword("purchase.reviewer@approval.com", "DemoApprover123!", "RotatedDash123!");
        purchaseApprover2Token = loginAndRotatePassword("purchase.manager@approval.com", "DemoApprover123!", "RotatedDash123!");
    }

    @Test
    void enforcesSequentialVisibilityDocumentIsolationAndHistoryRetentionAcrossAllFourApprovers() throws Exception {
        JsonNode invoiceDoc = uploadPdf(submitterToken, "Vendor Cloud Invoice", "INVOICE", "invoice-cloud.pdf");
        Long invoiceDocId = invoiceDoc.get("id").asLong();
        Long invStep1TaskId = invoiceDoc.get("approvalRequests").get(0).get("id").asLong();
        Long invStep2TaskId = invoiceDoc.get("approvalRequests").get(1).get("id").asLong();

        JsonNode purchaseDoc = uploadPdf(submitterToken, "Lab Monitors PR", "PURCHASE_REQUEST", "monitors-pr.pdf");
        Long prDocId = purchaseDoc.get("id").asLong();
        Long prStep1TaskId = purchaseDoc.get("approvalRequests").get(0).get("id").asLong();
        Long prStep2TaskId = purchaseDoc.get("approvalRequests").get(1).get("id").asLong();

        // 1. Invoice Approver 1 sees ONLY pending Invoice Level 1 task; cannot access Purchase Request
        mockMvc.perform(get("/api/approvals/pending")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + invoiceApprover1Token))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.content.length()").value(1))
            .andExpect(jsonPath("$.content[0].id").value(invStep1TaskId))
            .andExpect(jsonPath("$.content[0].documentTitle").value("Vendor Cloud Invoice"))
            .andExpect(jsonPath("$.content[0].stepOrder").value(1));

        mockMvc.perform(get("/api/documents/" + prDocId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + invoiceApprover1Token))
            .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/documents/" + prDocId + "/download")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + invoiceApprover1Token))
            .andExpect(status().isForbidden());

        // 2. Invoice Approver 2 sees 0 pending tasks BEFORE Level 1 approval & CANNOT inspect or download Invoice yet!
        mockMvc.perform(get("/api/approvals/pending")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + invoiceApprover2Token))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.content.length()").value(0));

        MvcResult prematureTaskRes = mockMvc.perform(get("/api/approvals/" + invStep2TaskId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + invoiceApprover2Token))
            .andExpect(status().isForbidden())
            .andReturn();
        assertThat(prematureTaskRes.getResponse().getContentAsString()).doesNotContain("Vendor Cloud Invoice");

        mockMvc.perform(get("/api/documents/" + invoiceDocId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + invoiceApprover2Token))
            .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/documents/" + invoiceDocId + "/download")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + invoiceApprover2Token))
            .andExpect(status().isForbidden());

        // 3. Purchase Approver 1 sees ONLY Purchase Request Level 1; Purchase Approver 2 sees 0 pending tasks
        mockMvc.perform(get("/api/approvals/pending")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + purchaseApprover1Token))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.content.length()").value(1))
            .andExpect(jsonPath("$.content[0].id").value(prStep1TaskId));

        mockMvc.perform(get("/api/approvals/pending")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + purchaseApprover2Token))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.content.length()").value(0));

        // 4. Invoice Approver 1 approves Level 1 -> activates Level 2 for Invoice Approver 2
        mockMvc.perform(post("/api/approvals/" + invStep1TaskId + "/approve")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + invoiceApprover1Token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"comments\":\"Level 1 line items verified\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("IN_REVIEW"));

        // Invoice Approver 1 now sees task in /history (approvedTasks = 1) and can still view/download completed task
        mockMvc.perform(get("/api/approvals/dashboard")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + invoiceApprover1Token))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.pendingTasks").value(0))
            .andExpect(jsonPath("$.approvedTasks").value(1))
            .andExpect(jsonPath("$.rejectedTasks").value(0));

        mockMvc.perform(get("/api/approvals/history")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + invoiceApprover1Token))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.content.length()").value(1))
            .andExpect(jsonPath("$.content[0].status").value("APPROVED"));

        mockMvc.perform(get("/api/approvals/" + invStep1TaskId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + invoiceApprover1Token))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("APPROVED"));

        mockMvc.perform(get("/api/documents/" + invoiceDocId + "/download")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + invoiceApprover1Token))
            .andExpect(status().isOk());

        // 5. Invoice Approver 2 NOW sees Invoice Level 2 in /pending, sees Level 1 comments in /approvals/{id}, and can download
        mockMvc.perform(get("/api/approvals/pending")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + invoiceApprover2Token))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.content.length()").value(1))
            .andExpect(jsonPath("$.content[0].id").value(invStep2TaskId))
            .andExpect(jsonPath("$.content[0].stepOrder").value(2));

        mockMvc.perform(get("/api/approvals/" + invStep2TaskId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + invoiceApprover2Token))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.document.title").value("Vendor Cloud Invoice"))
            .andExpect(jsonPath("$.document.approvalRequests[0].comments").value("Level 1 line items verified"));

        mockMvc.perform(get("/api/documents/" + invoiceDocId + "/download")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + invoiceApprover2Token))
            .andExpect(status().isOk());

        // 6. Purchase Approver 1 rejects PR Level 1 -> requires comment, stops workflow, Purchase Approver 2 still blocked
        mockMvc.perform(post("/api/approvals/" + prStep1TaskId + "/reject")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + purchaseApprover1Token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"comments\":\"   \"}"))
            .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/approvals/" + prStep1TaskId + "/reject")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + purchaseApprover1Token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"comments\":\"Missing competitive vendor quote\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("REJECTED"));

        mockMvc.perform(get("/api/approvals/dashboard")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + purchaseApprover1Token))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.pendingTasks").value(0))
            .andExpect(jsonPath("$.rejectedTasks").value(1));

        // Purchase Approver 2 never received the task (status CANCELLED) -> 0 history and 403 Forbidden on inspect/download
        mockMvc.perform(get("/api/approvals/history")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + purchaseApprover2Token))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.content.length()").value(0));

        mockMvc.perform(get("/api/approvals/" + prStep2TaskId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + purchaseApprover2Token))
            .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/documents/" + prDocId + "/download")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + purchaseApprover2Token))
            .andExpect(status().isForbidden());
    }

    private JsonNode uploadPdf(String token, String title, String docTypeCode, String filename) throws Exception {
        byte[] pdfBytes = ("%PDF-1.4\n" + title + "\n%%EOF").getBytes(StandardCharsets.UTF_8);
        MockMultipartFile file = new MockMultipartFile("file", filename, FileStorageService.MIME_PDF, pdfBytes);
        MvcResult res = mockMvc.perform(multipart("/api/documents")
                .file(file)
                .param("title", title)
                .param("documentTypeCode", docTypeCode)
                .param("description", "Submitted for sequential review")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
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
