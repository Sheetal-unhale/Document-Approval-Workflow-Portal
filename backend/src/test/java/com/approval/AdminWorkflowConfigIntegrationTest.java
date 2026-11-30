package com.approval;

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
class AdminWorkflowConfigIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private AdminBootstrapRunner adminBootstrapRunner;

    private String adminToken;
    private String submitterToken;
    private Long submitterId;
    private Long approverAId;
    private Long approverBId;
    private Long approverCId;
    private Long invoiceTypeId;

    @BeforeEach
    void setUp() throws Exception {
        adminBootstrapRunner.bootstrapAdminIfConfigured(
            "wf.admin@approval.local",
            "AdminWfPass123!",
            "Workflow Admin"
        );
        adminToken = loginAndGetToken("wf.admin@approval.local", "AdminWfPass123!");

        JsonNode subNode = registerSubmitter("Workflow Submitter", "wf.sub@approval.local", "SubWfPass123!");
        submitterToken = subNode.get("accessToken").asText();
        submitterId = subNode.get("user").get("id").asLong();

        approverAId = createApprover("Approver Alpha", "alpha.approver@approval.local");
        approverBId = createApprover("Approver Beta", "beta.approver@approval.local");
        approverCId = createApprover("Approver Gamma", "gamma.approver@approval.local");

        MvcResult docTypesRes = mockMvc.perform(get("/api/admin/document-types")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
            .andExpect(status().isOk())
            .andReturn();

        JsonNode docTypes = objectMapper.readTree(docTypesRes.getResponse().getContentAsString());
        for (JsonNode node : docTypes) {
            if ("INVOICE".equals(node.get("code").asText())) {
                invoiceTypeId = node.get("id").asLong();
            }
        }
    }

    @Test
    void validWorkflowConfigurationAndDynamicReassignmentRoutesNewSubmissionsFromDatabase() throws Exception {
        // Create & edit a new document type via Admin endpoints
        MvcResult createDtRes = mockMvc.perform(post("/api/admin/document-types")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "code": "CAPEX_PROPOSAL",
                      "name": "CapEx Proposal",
                      "description": "Initial description",
                      "active": true
                    }
                    """))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.code").value("CAPEX_PROPOSAL"))
            .andExpect(jsonPath("$.workflowComplete").value(false))
            .andReturn();

        Long capexId = objectMapper.readTree(createDtRes.getResponse().getContentAsString()).get("id").asLong();

        mockMvc.perform(put("/api/admin/document-types/" + capexId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "name": "Capital Expenditure Proposal",
                      "description": "Updated description",
                      "active": true
                    }
                    """))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.name").value("Capital Expenditure Proposal"))
            .andExpect(jsonPath("$.description").value("Updated description"));

        // Configure Level 1 = Approver A, Level 2 = Approver B on INVOICE
        mockMvc.perform(put("/api/admin/document-types/" + invoiceTypeId + "/workflow")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "approver1Id": %d,
                      "approver2Id": %d
                    }
                    """.formatted(approverAId, approverBId)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.documentTypeCode").value("INVOICE"))
            .andExpect(jsonPath("$.steps.length()").value(2))
            .andExpect(jsonPath("$.steps[0].stepOrder").value(1))
            .andExpect(jsonPath("$.steps[0].approverId").value(approverAId))
            .andExpect(jsonPath("$.steps[1].stepOrder").value(2))
            .andExpect(jsonPath("$.steps[1].approverId").value(approverBId));

        // Verify GET /api/admin/document-types/{id}/workflow returns saved steps
        mockMvc.perform(get("/api/admin/document-types/" + invoiceTypeId + "/workflow")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.steps[0].approverEmail").value("alpha.approver@approval.local"))
            .andExpect(jsonPath("$.steps[1].approverEmail").value("beta.approver@approval.local"));

        // Reassign INVOICE workflow to Level 1 = Approver B, Level 2 = Approver C and verify new submission uses DB config
        mockMvc.perform(put("/api/admin/document-types/" + invoiceTypeId + "/workflow")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "level1ApproverId": %d,
                      "level2ApproverId": %d
                    }
                    """.formatted(approverBId, approverCId)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.steps[0].approverId").value(approverBId))
            .andExpect(jsonPath("$.steps[1].approverId").value(approverCId));

        mockMvc.perform(post("/api/documents")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + submitterToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "title": "Dynamic Routing Invoice",
                      "description": "Uses reassigned workflow",
                      "documentTypeCode": "INVOICE"
                    }
                    """))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.approvalRequests[0].approverId").value(approverBId))
            .andExpect(jsonPath("$.approvalRequests[1].approverId").value(approverCId));
    }

    @Test
    void rejectsMissingApproverAndBlocksSubmissionWhenWorkflowConfigurationIsIncomplete() throws Exception {
        // Submission before INVOICE workflow is configured -> 409 Conflict
        mockMvc.perform(post("/api/documents")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + submitterToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "title": "Unconfigured Invoice",
                      "documentTypeCode": "INVOICE"
                    }
                    """))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.status").value(409));

        // Missing Level 2 approver field -> 400 Bad Request
        mockMvc.perform(put("/api/admin/document-types/" + invoiceTypeId + "/workflow")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "approver1Id": %d
                    }
                    """.formatted(approverAId)))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.fieldErrors.approver2Id").isNotEmpty());

        // Non-existent approver user ID -> 404 Not Found
        mockMvc.perform(put("/api/admin/document-types/" + invoiceTypeId + "/workflow")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "approver1Id": %d,
                      "approver2Id": 999999
                    }
                    """.formatted(approverAId)))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.status").value(404));
    }

    @Test
    void rejectsDuplicateApproverAndNonApproverRoleSelection() throws Exception {
        // Same approver for Level 1 and Level 2 -> 400 Bad Request
        mockMvc.perform(put("/api/admin/document-types/" + invoiceTypeId + "/workflow")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "approver1Id": %d,
                      "approver2Id": %d
                    }
                    """.formatted(approverAId, approverAId)))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.status").value(400));

        // Selecting a SUBMITTER (non-APPROVER) user -> 400 Bad Request
        mockMvc.perform(put("/api/admin/document-types/" + invoiceTypeId + "/workflow")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "approver1Id": %d,
                      "approver2Id": %d
                    }
                    """.formatted(submitterId, approverBId)))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.status").value(400));
    }

    @Test
    void rejectsInactiveApproverInWorkflowAndBlocksNewAssignmentsWhenApproverDeactivated() throws Exception {
        // Deactivate Approver C
        mockMvc.perform(patch("/api/admin/approvers/" + approverCId + "/status")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"active\": false}"))
            .andExpect(status().isOk());

        // Attempting to configure inactive Approver C -> 400 Bad Request
        mockMvc.perform(put("/api/admin/document-types/" + invoiceTypeId + "/workflow")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "approver1Id": %d,
                      "approver2Id": %d
                    }
                    """.formatted(approverAId, approverCId)))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.status").value(400));

        // Configure valid active Approvers A & B, then deactivate Approver B and verify new submission is blocked
        mockMvc.perform(put("/api/admin/document-types/" + invoiceTypeId + "/workflow")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "approver1Id": %d,
                      "approver2Id": %d
                    }
                    """.formatted(approverAId, approverBId)))
            .andExpect(status().isOk());

        mockMvc.perform(patch("/api/admin/approvers/" + approverBId + "/status")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"active\": false}"))
            .andExpect(status().isOk());

        mockMvc.perform(post("/api/documents")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + submitterToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "title": "Invoice With Deactivated Step 2 Approver",
                      "documentTypeCode": "INVOICE"
                    }
                    """))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.status").value(409));
    }

    @Test
    void deactivatingDocumentTypePreventsDocumentSubmission() throws Exception {
        // Configure valid workflow on INVOICE
        mockMvc.perform(put("/api/admin/document-types/" + invoiceTypeId + "/workflow")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "approver1Id": %d,
                      "approver2Id": %d
                    }
                    """.formatted(approverAId, approverBId)))
            .andExpect(status().isOk());

        // Deactivate INVOICE document type via PUT /api/admin/document-types/{id}
        mockMvc.perform(put("/api/admin/document-types/" + invoiceTypeId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "name": "Invoice",
                      "description": "Temporarily disabled",
                      "active": false
                    }
                    """))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.active").value(false));

        // Attempt to submit an INVOICE -> 400 Bad Request
        mockMvc.perform(post("/api/documents")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + submitterToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "title": "Blocked Inactive Type Invoice",
                      "documentTypeCode": "INVOICE"
                    }
                    """))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.status").value(400));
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

    private JsonNode registerSubmitter(String fullName, String email, String password) throws Exception {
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
        return objectMapper.readTree(res.getResponse().getContentAsString());
    }

    private Long createApprover(String fullName, String email) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/admin/approvers")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "fullName": "%s",
                      "email": "%s",
                      "password": "ApproverInit123!",
                      "mustChangePassword": true
                    }
                    """.formatted(fullName, email)))
            .andExpect(status().isCreated())
            .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).get("id").asLong();
    }
}
