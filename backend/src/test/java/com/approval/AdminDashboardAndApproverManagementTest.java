package com.approval;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasItem;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.approval.config.AdminBootstrapRunner;
import com.approval.entity.User;
import com.approval.repository.UserRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class AdminDashboardAndApproverManagementTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private AdminBootstrapRunner adminBootstrapRunner;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    private String adminToken;

    @BeforeEach
    void setUp() throws Exception {
        adminBootstrapRunner.bootstrapAdminIfConfigured(
            "dashboard.admin@approval.local",
            "AdminDashboard123!",
            "Dashboard Admin"
        );
        adminToken = loginAndGetToken("dashboard.admin@approval.local", "AdminDashboard123!");
    }

    @Test
    void seedsFourDemoApproversWithUniqueIdentitiesBcryptMustChangePasswordAndWorkflowRoles() throws Exception {
        List<User> demoApprovers = adminBootstrapRunner.bootstrapDemoApproversIfConfigured(
            "InvRevSeed123!",
            "InvMgrSeed123!",
            "PurRevSeed123!",
            "PurMgrSeed123!"
        );

        assertThat(demoApprovers).hasSize(4);
        assertThat(demoApprovers)
            .extracting(User::getEmail)
            .containsExactly(
                "invoice.reviewer@approval.com",
                "invoice.manager@approval.com",
                "purchase.reviewer@approval.com",
                "purchase.manager@approval.com"
            );

        for (User u : demoApprovers) {
            assertThat(u.isMustChangePassword()).isTrue();
            assertThat(u.isActive()).isTrue();
            assertThat(u.getPasswordHash()).startsWith("$2");
        }

        assertThat(passwordEncoder.matches(
            "InvRevSeed123!",
            userRepository.findByEmailIgnoreCase("invoice.reviewer@approval.com").orElseThrow().getPasswordHash()
        )).isTrue();

        MvcResult listRes = mockMvc.perform(get("/api/admin/approvers")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(4))
            .andExpect(jsonPath("$[*].email", containsInAnyOrder(
                "invoice.reviewer@approval.com",
                "invoice.manager@approval.com",
                "purchase.reviewer@approval.com",
                "purchase.manager@approval.com"
            )))
            .andExpect(jsonPath("$[?(@.email=='invoice.reviewer@approval.com')].assignedWorkflowRoles[0]")
                .value(hasItem("INVOICE (Step 1)")))
            .andExpect(jsonPath("$[?(@.email=='invoice.manager@approval.com')].assignedWorkflowRoles[0]")
                .value(hasItem("INVOICE (Step 2)")))
            .andExpect(jsonPath("$[?(@.email=='purchase.reviewer@approval.com')].assignedWorkflowRoles[0]")
                .value(hasItem("PURCHASE_REQUEST (Step 1)")))
            .andExpect(jsonPath("$[?(@.email=='purchase.manager@approval.com')].assignedWorkflowRoles[0]")
                .value(hasItem("PURCHASE_REQUEST (Step 2)")))
            .andReturn();

        String body = listRes.getResponse().getContentAsString();
        assertThat(body).doesNotContain("InvRevSeed123!");
        assertThat(body).doesNotContain("passwordHash");
    }

    @Test
    void adminCanCreateEditDeactivateAndResetPasswordForApprover() throws Exception {
        // 1. Create approver
        MvcResult createRes = mockMvc.perform(post("/api/admin/approvers")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "fullName": "Finance Approver",
                      "email": "finance.approver@approval.com",
                      "password": "InitialPass123!",
                      "mustChangePassword": true
                    }
                    """))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.email").value("finance.approver@approval.com"))
            .andExpect(jsonPath("$.mustChangePassword").value(true))
            .andExpect(jsonPath("$.active").value(true))
            .andReturn();

        Long approverId = objectMapper.readTree(createRes.getResponse().getContentAsString()).get("id").asLong();

        // 2. Edit approver profile
        mockMvc.perform(put("/api/admin/approvers/" + approverId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "fullName": "Senior Finance Approver",
                      "email": "sr.finance.approver@approval.com"
                    }
                    """))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.fullName").value("Senior Finance Approver"))
            .andExpect(jsonPath("$.email").value("sr.finance.approver@approval.com"));

        // 3.Approver changes password so mustChangePassword becomes false
        String approverToken = loginAndGetToken("sr.finance.approver@approval.com", "InitialPass123!");
        mockMvc.perform(post("/api/auth/change-password")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + approverToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "currentPassword": "InitialPass123!",
                      "newPassword": "ChangedByApprover456!"
                    }
                    """))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.mustChangePassword").value(false));

        // 4. Admin resets approver initial password -> mustChangePassword becomes true again
        MvcResult resetRes = mockMvc.perform(post("/api/admin/approvers/" + approverId + "/reset-password")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "newTemporaryPassword": "AdminResetTemp789!"
                    }
                    """))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.mustChangePassword").value(true))
            .andReturn();

        assertThat(resetRes.getResponse().getContentAsString()).doesNotContain("AdminResetTemp789!");

        // Verify approver can log in with reset temporary password
        mockMvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "email": "sr.finance.approver@approval.com",
                      "password": "AdminResetTemp789!"
                    }
                    """))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.user.mustChangePassword").value(true));

        // 5. Deactivate and re-activate approver
        mockMvc.perform(patch("/api/admin/approvers/" + approverId + "/status")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"active\": false}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.active").value(false));

        mockMvc.perform(patch("/api/admin/approvers/" + approverId + "/status")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"active\": true}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.active").value(true));
    }

    @Test
    void adminDashboardReturnsAccurateCountsAndRecentSubmissionsAndForbidsNonAdmins() throws Exception {
        adminBootstrapRunner.bootstrapDemoApproversIfConfigured("DemoSeedPass123!");

        // Register 2 submitters
        String sub1Token = registerSubmitterAndGetToken("Sub One", "sub1@approval.com", "SubPass123!");
        String sub2Token = registerSubmitterAndGetToken("Sub Two", "sub2@approval.com", "SubPass123!");

        String invRevToken = loginAndRotatePassword("invoice.reviewer@approval.com", "DemoSeedPass123!", "RotatedSeed123!");
        String invMgrToken = loginAndRotatePassword("invoice.manager@approval.com", "DemoSeedPass123!", "RotatedSeed123!");
        String purRevToken = loginAndRotatePassword("purchase.reviewer@approval.com", "DemoSeedPass123!", "RotatedSeed123!");

        // Submit 3 documents: 1 left pending, 1 fully approved, 1 rejected
        submitDoc(sub1Token, "Pending Cloud Invoice", "INVOICE");

        JsonNode docToApprove = submitDoc(sub1Token, "Approved Audit Invoice", "INVOICE");
        Long approveTask1 = docToApprove.get("approvalRequests").get(0).get("id").asLong();
        Long approveTask2 = docToApprove.get("approvalRequests").get(1).get("id").asLong();

        mockMvc.perform(post("/api/tasks/" + approveTask1 + "/approve")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + invRevToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"comments\":\"Step 1 OK\"}"))
            .andExpect(status().isOk());
        mockMvc.perform(post("/api/tasks/" + approveTask2 + "/approve")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + invMgrToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"comments\":\"Step 2 OK\"}"))
            .andExpect(status().isOk());

        JsonNode docToReject = submitDoc(sub2Token, "Rejected Hardware PR", "PURCHASE_REQUEST");
        Long rejectTask1 = docToReject.get("approvalRequests").get(0).get("id").asLong();
        mockMvc.perform(post("/api/tasks/" + rejectTask1 + "/reject")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + purRevToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"comments\":\"Budget exceeded\"}"))
            .andExpect(status().isOk());

        // Verify GET /api/admin/dashboard metrics
        mockMvc.perform(get("/api/admin/dashboard")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalSubmitters").value(2))
            .andExpect(jsonPath("$.activeApprovers").value(4))
            .andExpect(jsonPath("$.totalDocuments").value(3))
            .andExpect(jsonPath("$.pendingDocuments").value(1))
            .andExpect(jsonPath("$.approvedDocuments").value(1))
            .andExpect(jsonPath("$.rejectedDocuments").value(1))
            .andExpect(jsonPath("$.recentSubmissions.length()").value(3));

        // Verify SUBMITTER and APPROVER are forbidden from /api/admin/dashboard
        mockMvc.perform(get("/api/admin/dashboard")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + sub1Token))
            .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/admin/dashboard")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + invRevToken))
            .andExpect(status().isForbidden());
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

    private String loginAndRotatePassword(String email, String initialPassword, String newPassword)
            throws Exception {
        String tempToken = loginAndGetToken(email, initialPassword);
        mockMvc.perform(post("/api/auth/change-password")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + tempToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"currentPassword": "%s", "newPassword": "%s"}
                    """.formatted(initialPassword, newPassword)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.mustChangePassword").value(false));
        return loginAndGetToken(email, newPassword);
    }

    private String registerSubmitterAndGetToken(String fullName, String email, String password) throws Exception {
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

    private JsonNode submitDoc(String token, String title, String docTypeCode) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/documents")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "title": "%s",
                      "description": "Test submission",
                      "documentTypeCode": "%s",
                      "originalFilename": "doc.pdf"
                    }
                    """.formatted(title, docTypeCode)))
            .andExpect(status().isCreated())
            .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString());
    }
}
