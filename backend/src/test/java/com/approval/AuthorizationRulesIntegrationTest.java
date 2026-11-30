package com.approval;

import static org.assertj.core.api.Assertions.assertThat;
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
class AuthorizationRulesIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private AdminBootstrapRunner adminBootstrapRunner;

    private String adminToken;
    private String submitterAToken;
    private Long submitterAId;
    private String submitterBToken;
    private Long submitterBId;
    private String approver1Token;
    private Long approver1Id;
    private String approver2Token;
    private Long approver2Id;
    private String approver3Token;
    private Long approver3Id;

    @BeforeEach
    void setUpRolesAndWorkflow() throws Exception {
        adminBootstrapRunner.bootstrapAdminIfConfigured(
            "root.admin@approval.local",
            "AdminPass123!",
            "Root Admin"
        );
        adminToken = loginAndGetToken("root.admin@approval.local", "AdminPass123!");

        JsonNode subA = registerSubmitter("Submitter Alpha", "sub.alpha@approval.local", "AlphaPass123!");
        submitterAToken = subA.get("accessToken").asText();
        submitterAId = subA.get("user").get("id").asLong();

        JsonNode subB = registerSubmitter("Submitter Beta", "sub.beta@approval.local", "BetaPass123!");
        submitterBToken = subB.get("accessToken").asText();
        submitterBId = subB.get("user").get("id").asLong();

        approver1Id = createApproverAsAdmin("Invoice Approver 1", "inv.app1@approval.local", "Approver123!");
        approver1Token = loginAndGetToken("inv.app1@approval.local", "Approver123!");

        approver2Id = createApproverAsAdmin("Invoice Approver 2", "inv.app2@approval.local", "Approver123!");
        approver2Token = loginAndGetToken("inv.app2@approval.local", "Approver123!");

        approver3Id = createApproverAsAdmin("Unassigned Approver 3", "other.app3@approval.local", "Approver123!");
        approver3Token = loginAndGetToken("other.app3@approval.local", "Approver123!");

        // Admin configures INVOICE two-step workflow: Approver 1 -> Approver 2
        mockMvc.perform(put("/api/admin/workflow-configs/INVOICE")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "approver1Id": %d,
                      "approver2Id": %d
                    }
                    """.formatted(approver1Id, approver2Id)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.steps.length()").value(2));
    }

    @Test
    void submitterCanOnlyAccessOwnDocumentsAndCannotSpoofSubmittedByUserId() throws Exception {
        // Submitter B attempts to spoof Submitter A's user ID in request payload
        String spoofedCreatePayload = """
            {
              "title": "Confidential Submitter B Invoice",
              "description": "Internal consulting fees",
              "documentTypeCode": "INVOICE",
              "originalFilename": "secret-b.pdf",
              "submittedBy": %d,
              "userId": %d
            }
            """.formatted(submitterAId, submitterAId);

        MvcResult createResult = mockMvc.perform(post("/api/documents")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + submitterBToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(spoofedCreatePayload))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.submittedById").value(submitterBId))
            .andExpect(jsonPath("$.submittedByEmail").value("sub.beta@approval.local"))
            .andReturn();

        Long docBId = objectMapper.readTree(createResult.getResponse().getContentAsString()).get("id").asLong();

        // Submitter A lists own documents -> must NOT contain Submitter B's document
        mockMvc.perform(get("/api/documents/my")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + submitterAToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.content.length()").value(0));

        // Submitter A tries to fetch Submitter B's document by ID -> 403 Forbidden without leaking title/filename
        MvcResult forbiddenResult = mockMvc.perform(get("/api/documents/" + docBId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + submitterAToken))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.status").value(403))
            .andExpect(jsonPath("$.error").value("FORBIDDEN"))
            .andReturn();

        String errorJson = forbiddenResult.getResponse().getContentAsString();
        assertThat(errorJson).doesNotContain("Confidential Submitter B Invoice");
        assertThat(errorJson).doesNotContain("secret-b.pdf");
        assertThat(errorJson).doesNotContain("sub.beta@approval.local");
    }

    @Test
    void approverCanOnlyAccessAndActOnTasksAssignedToTheirAuthenticatedUserId() throws Exception {
        JsonNode createdDoc = submitInvoiceAs(submitterAToken, "Server Hardware Invoice");
        Long docId = createdDoc.get("id").asLong();
        Long step1TaskId = createdDoc.get("approvalRequests").get(0).get("id").asLong();
        Long step2TaskId = createdDoc.get("approvalRequests").get(1).get("id").asLong();

        // Approver 1 sees Step 1 task in their assigned tasks
        mockMvc.perform(get("/api/tasks")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + approver1Token))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.content.length()").value(1))
            .andExpect(jsonPath("$.content[0].id").value(step1TaskId));

        // Approver 3 (unassigned) sees 0 tasks
        mockMvc.perform(get("/api/tasks")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + approver3Token))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.content.length()").value(0));

        // Approver 3 cannot view, approve, or reject Approver 1's task -> 403 Forbidden without leaking details
        MvcResult taskForbidden = mockMvc.perform(get("/api/tasks/" + step1TaskId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + approver3Token))
            .andExpect(status().isForbidden())
            .andReturn();
        assertThat(taskForbidden.getResponse().getContentAsString()).doesNotContain("Server Hardware Invoice");

        mockMvc.perform(post("/api/tasks/" + step1TaskId + "/approve")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + approver3Token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"comments\":\"Unauthorized approve attempt\"}"))
            .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/tasks/" + step1TaskId + "/reject")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + approver3Token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"comments\":\"Unauthorized reject attempt\"}"))
            .andExpect(status().isForbidden());

        // Approver 3 cannot view the unassigned document either -> 403 Forbidden
        mockMvc.perform(get("/api/documents/" + docId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + approver3Token))
            .andExpect(status().isForbidden());

        // Approver 2 cannot approve Step 2 before Step 1 is approved -> 409 Conflict
        mockMvc.perform(post("/api/tasks/" + step2TaskId + "/approve")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + approver2Token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"comments\":\"Out of order approval\"}"))
            .andExpect(status().isConflict());

        // Approver 1 approves Step 1 -> Step 2 becomes PENDING
        mockMvc.perform(post("/api/tasks/" + step1TaskId + "/approve")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + approver1Token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"comments\":\"Level 1 approved\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("IN_REVIEW"))
            .andExpect(jsonPath("$.approvalRequests[0].status").value("APPROVED"))
            .andExpect(jsonPath("$.approvalRequests[1].status").value("PENDING"));

        // Approver 2 approves Step 2 -> Document becomes APPROVED
        mockMvc.perform(post("/api/tasks/" + step2TaskId + "/approve")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + approver2Token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"comments\":\"Level 2 final approval\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("APPROVED"))
            .andExpect(jsonPath("$.approvalRequests[1].status").value("APPROVED"));
    }

    @Test
    void adminCanViewAllDocumentsAndManageWorkflowsButCannotApproveOrRejectTasks() throws Exception {
        JsonNode createdDoc = submitInvoiceAs(submitterAToken, "Admin Inspection Invoice");
        Long docId = createdDoc.get("id").asLong();
        Long step1TaskId = createdDoc.get("approvalRequests").get(0).get("id").asLong();

        // Admin can view all documents and inspect specific document details
        mockMvc.perform(get("/api/admin/documents")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.content.length()").value(1))
            .andExpect(jsonPath("$.content[0].id").value(docId));

        mockMvc.perform(get("/api/documents/" + docId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.title").value("Admin Inspection Invoice"));

        // Admin CANNOT approve or reject the task just because of ADMIN role -> 403 Forbidden
        mockMvc.perform(post("/api/tasks/" + step1TaskId + "/approve")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"comments\":\"Admin override attempt\"}"))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.status").value(403));

        mockMvc.perform(post("/api/tasks/" + step1TaskId + "/reject")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"comments\":\"Admin reject attempt\"}"))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.status").value(403));

        // Submitter and Approver cannot access Admin endpoints -> 403 Forbidden
        mockMvc.perform(get("/api/admin/documents")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + submitterAToken))
            .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/admin/approvers")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + approver1Token))
            .andExpect(status().isForbidden());
    }

    @Test
    void inactiveAccountsCannotAuthenticateOrPerformProtectedActions() throws Exception {
        // Admin deactivates Submitter A
        mockMvc.perform(patch("/api/admin/users/" + submitterAId + "/status")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"active\": false}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.active").value(false));

        // Submitter A's existing JWT token can no longer access protected endpoints -> 401 Unauthorized
        mockMvc.perform(get("/api/documents/my")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + submitterAToken))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.status").value(401));

        // Submitter A cannot log in while inactive -> 401 Unauthorized
        mockMvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "email": "sub.alpha@approval.local",
                      "password": "AlphaPass123!"
                    }
                    """))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.status").value(401));
    }

    @Test
    void returns404ForNonExistentDocumentOrTask() throws Exception {
        mockMvc.perform(get("/api/documents/999999")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + submitterAToken))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.status").value(404));

        mockMvc.perform(get("/api/tasks/999999")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + approver1Token))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.status").value(404));
    }

    private JsonNode registerSubmitter(String fullName, String email, String password) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "fullName": "%s",
                      "email": "%s",
                      "password": "%s",
                      "role": "ADMIN",
                      "roles": ["ADMIN", "APPROVER"]
                    }
                    """.formatted(fullName, email, password)))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.user.roles.length()").value(1))
            .andExpect(jsonPath("$.user.roles[0]").value("SUBMITTER"))
            .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString());
    }

    private Long createApproverAsAdmin(String fullName, String email, String password) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/admin/approvers")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "fullName": "%s",
                      "email": "%s",
                      "password": "%s",
                      "mustChangePassword": false
                    }
                    """.formatted(fullName, email, password)))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.roles[0]").value("APPROVER"))
            .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).get("id").asLong();
    }

    private String loginAndGetToken(String email, String password) throws Exception {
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

    private JsonNode submitInvoiceAs(String token, String title) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/documents")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "title": "%s",
                      "description": "Automated test invoice",
                      "documentTypeCode": "INVOICE",
                      "originalFilename": "invoice.pdf"
                    }
                    """.formatted(title)))
            .andExpect(status().isCreated())
            .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString());
    }
}
