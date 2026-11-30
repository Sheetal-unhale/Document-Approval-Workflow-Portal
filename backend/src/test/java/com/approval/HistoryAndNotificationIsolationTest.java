package com.approval;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.approval.config.AdminBootstrapRunner;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class HistoryAndNotificationIsolationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private AdminBootstrapRunner adminBootstrapRunner;

    private String adminToken;
    private String submitterAToken;
    private String submitterBToken;
    private String invoiceApprover1Token;
    private String invoiceApprover2Token;
    private String purchaseApprover1Token;

    @BeforeEach
    void setUp() throws Exception {
        adminBootstrapRunner.bootstrapAdminIfConfigured(
            "audit.admin@approval.local",
            "AuditAdmin123!",
            "Audit Admin"
        );
        adminBootstrapRunner.bootstrapDemoApproversIfConfigured("DemoAudit123!");

        adminToken = login("audit.admin@approval.local", "AuditAdmin123!");
        invoiceApprover1Token = loginAndRotatePassword("invoice.reviewer@approval.com", "DemoAudit123!", "RotatedAudit123!");
        invoiceApprover2Token = loginAndRotatePassword("invoice.manager@approval.com", "DemoAudit123!", "RotatedAudit123!");
        purchaseApprover1Token = loginAndRotatePassword("purchase.reviewer@approval.com", "DemoAudit123!", "RotatedAudit123!");

        submitterAToken = register("Submitter Alice", "alice.audit@approval.local", "AlicePass123!");
        submitterBToken = register("Submitter Bob", "bob.audit@approval.local", "BobPass123!");
    }

    @Test
    void enforcesHistoryVisibilityAcrossSubmitterApproverAndAdminWithoutCrossUserLeakage() throws Exception {
        JsonNode docA = createDoc(submitterAToken, "INVOICE", "Alice Confidential Legal Invoice");
        Long docAId = docA.get("id").asLong();
        Long step1Id = docA.get("approvalRequests").get(0).get("id").asLong();
        Long step2Id = docA.get("approvalRequests").get(1).get("id").asLong();

        // Submitter B CANNOT access Alice's history -> 403 Forbidden without leaking title/comments
        MvcResult forbiddenSubB = mockMvc.perform(get("/api/documents/" + docAId + "/history")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + submitterBToken))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.status").value(403))
            .andReturn();
        assertThat(forbiddenSubB.getResponse().getContentAsString()).doesNotContain("Alice Confidential Legal Invoice");

        // Unassigned Purchase Approver 1 & pre-activation Invoice Approver 2 CANNOT view history yet -> 403 Forbidden
        mockMvc.perform(get("/api/documents/" + docAId + "/history")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + purchaseApprover1Token))
            .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/documents/" + docAId + "/history")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + invoiceApprover2Token))
            .andExpect(status().isForbidden());

        // Assigned Level 1 Approver approves with comment; Level 2 approves with comment
        mockMvc.perform(post("/api/approvals/" + step1Id + "/approve")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + invoiceApprover1Token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"comments\":\"Verified retainer contract\"}"))
            .andExpect(status().isOk());

        mockMvc.perform(post("/api/approvals/" + step2Id + "/approve")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + invoiceApprover2Token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"comments\":\"Executive approval granted\"}"))
            .andExpect(status().isOk());

        // Submitter A sees complete chronological history (SUBMITTED -> APPROVED L1 -> APPROVED L2) with actors & timestamps
        mockMvc.perform(get("/api/documents/" + docAId + "/history")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + submitterAToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(3))
            .andExpect(jsonPath("$[0].action").value("SUBMITTED"))
            .andExpect(jsonPath("$[0].actionByFullName").value("Submitter Alice"))
            .andExpect(jsonPath("$[0].actionAt").isNotEmpty())
            .andExpect(jsonPath("$[1].action").value("APPROVED"))
            .andExpect(jsonPath("$[1].stepOrder").value(1))
            .andExpect(jsonPath("$[1].comments").value("Verified retainer contract"))
            .andExpect(jsonPath("$[2].action").value("APPROVED"))
            .andExpect(jsonPath("$[2].stepOrder").value(2))
            .andExpect(jsonPath("$[2].comments").value("Executive approval granted"));

        // Both Invoice Approver 1 & 2 (authorized completed tasks) and Admin can view full history
        mockMvc.perform(get("/api/documents/" + docAId + "/history")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + invoiceApprover1Token))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(3));

        mockMvc.perform(get("/api/documents/" + docAId + "/history")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + invoiceApprover2Token))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(3));

        mockMvc.perform(get("/api/documents/" + docAId + "/history")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(3));
    }

    @Test
    void deliversTaskAssignedApprovedAndRejectedNotificationsWithoutLeakingAcrossUsers() throws Exception {
        // 1. Submitter A submits Invoice -> ONLY Invoice Approver 1 gets TASK_ASSIGNED notification
        JsonNode docA = createDoc(submitterAToken, "INVOICE", "Q4 Security Audit Invoice");
        Long step1Id = docA.get("approvalRequests").get(0).get("id").asLong();
        Long step2Id = docA.get("approvalRequests").get(1).get("id").asLong();

        MvcResult app1NotifRes = mockMvc.perform(get("/api/notifications")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + invoiceApprover1Token))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.unreadCount").value(1))
            .andExpect(jsonPath("$.notifications.length()").value(1))
            .andExpect(jsonPath("$.notifications[0].type").value("TASK_ASSIGNED"))
            .andExpect(jsonPath("$.notifications[0].message", containsString("Q4 Security Audit Invoice")))
            .andReturn();

        Long app1NotifId = objectMapper.readTree(app1NotifRes.getResponse().getContentAsString())
            .get("notifications").get(0).get("id").asLong();

        // Invoice Approver 2 and Submitter B see 0 notifications
        mockMvc.perform(get("/api/notifications")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + invoiceApprover2Token))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.unreadCount").value(0))
            .andExpect(jsonPath("$.notifications.length()").value(0));

        mockMvc.perform(get("/api/notifications")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + submitterBToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.unreadCount").value(0));

        // Submitter B attempting to mark Approver 1's notification read gets 403 Forbidden without leaking content
        MvcResult forbiddenMark = mockMvc.perform(patch("/api/notifications/" + app1NotifId + "/read")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + submitterBToken))
            .andExpect(status().isForbidden())
            .andReturn();
        assertThat(forbiddenMark.getResponse().getContentAsString()).doesNotContain("Q4 Security Audit Invoice");

        // Approver 1 marks own notification read -> unreadCount becomes 0
        mockMvc.perform(patch("/api/notifications/" + app1NotifId + "/read")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + invoiceApprover1Token))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.read").value(true));

        // 2. Approver 1 approves Level 1 -> Invoice Approver 2 receives TASK_ASSIGNED notification
        mockMvc.perform(post("/api/approvals/" + step1Id + "/approve")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + invoiceApprover1Token))
            .andExpect(status().isOk());

        mockMvc.perform(get("/api/notifications")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + invoiceApprover2Token))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.unreadCount").value(1))
            .andExpect(jsonPath("$.notifications[0].type").value("TASK_ASSIGNED"));

        // 3. Approver 2 approves Level 2 -> Submitter A receives DOCUMENT_APPROVED notification
        mockMvc.perform(post("/api/approvals/" + step2Id + "/approve")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + invoiceApprover2Token))
            .andExpect(status().isOk());

        mockMvc.perform(get("/api/notifications")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + submitterAToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.unreadCount").value(1))
            .andExpect(jsonPath("$.notifications[0].type").value("DOCUMENT_APPROVED"));

        // Submitter B still has 0 notifications
        mockMvc.perform(get("/api/notifications")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + submitterBToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.unreadCount").value(0));

        // 4. Submitter B submits Purchase Request and Purchase Approver 1 rejects -> Submitter B gets DOCUMENT_REJECTED
        JsonNode docB = createDoc(submitterBToken, "PURCHASE_REQUEST", "Bob Ergonomic Chairs PR");
        Long prStep1Id = docB.get("approvalRequests").get(0).get("id").asLong();

        mockMvc.perform(post("/api/approvals/" + prStep1Id + "/reject")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + purchaseApprover1Token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"comments\":\"Deferred to next quarter\"}"))
            .andExpect(status().isOk());

        mockMvc.perform(get("/api/notifications")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + submitterBToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.unreadCount").value(1))
            .andExpect(jsonPath("$.notifications[0].type").value("DOCUMENT_REJECTED"))
            .andExpect(jsonPath("$.notifications[0].message", containsString("Deferred to next quarter")));

        // Mark all read for Submitter B
        mockMvc.perform(post("/api/notifications/read-all")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + submitterBToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.unreadCount").value(0));
    }

    private JsonNode createDoc(String token, String docTypeCode, String title) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/documents")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "title": "%s",
                      "description": "Audit test document",
                      "documentTypeCode": "%s",
                      "originalFilename": "audit.pdf"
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

    private String register(String fullName, String email, String password) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "fullName": "%s",
                      "email": "%s",
                      "password": "%s"
                    }
                    """.formatted(fullName, email, password)))
            .andExpect(status().isCreated())
            .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).get("accessToken").asText();
    }
}
