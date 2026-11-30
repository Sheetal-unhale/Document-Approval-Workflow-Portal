package com.approval;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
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
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = "app.storage.upload-dir=target/pg-e2e-uploads")
@EnabledIfEnvironmentVariable(named = "VERIFY_REAL_POSTGRES", matches = "true")
class PostgresEnvConnectionTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private Flyway flyway;

    @Autowired
    private JdbcTemplate jdbcTemplate;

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

    @Test
    void connectsToRealPostgreSqlUsingEnvVarsAndAppliesFlywayMigrationsOnEmptyDatabase() throws Exception {
        mockMvc.perform(get("/actuator/health"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("UP"))
            .andExpect(jsonPath("$.components.db.status").value("UP"))
            .andExpect(jsonPath("$.components.db.details.database").value("PostgreSQL"));

        assertThat(flyway.info().current().getVersion().getVersion()).isEqualTo("6");

        List<String> tables = jdbcTemplate.queryForList(
            "SELECT table_name FROM information_schema.tables WHERE table_schema = 'public'",
            String.class
        );
        assertThat(tables)
            .contains(
                "users",
                "roles",
                "user_roles",
                "document_types",
                "workflow_steps",
                "documents",
                "approval_requests",
                "approval_history",
                "notifications",
                "flyway_schema_history"
            );
    }

    @Test
    void endToEndInvoiceWorkflowPersistsAndDownloadsOnRealPostgreSql() throws Exception {
        cleanTables();
        try {
            adminBootstrapRunner.bootstrapAdminIfConfigured(
                "pg.admin@approval.local",
                "PgAdminPass123!",
                "PG Admin"
            );
            String adminToken = login("pg.admin@approval.local", "PgAdminPass123!");

            Long inv1Id = createApprover(adminToken, "PG Invoice L1", "pg.inv1@approval.local", "PgPass123!");
            Long inv2Id = createApprover(adminToken, "PG Invoice L2", "pg.inv2@approval.local", "PgPass123!");

            MvcResult docTypesRes = mockMvc.perform(get("/api/admin/document-types")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andReturn();
            Long invoiceTypeId = null;
            for (JsonNode node : objectMapper.readTree(docTypesRes.getResponse().getContentAsString())) {
                if ("INVOICE".equals(node.get("code").asText())) {
                    invoiceTypeId = node.get("id").asLong();
                    break;
                }
            }
            assertThat(invoiceTypeId).isNotNull();

            mockMvc.perform(put("/api/admin/document-types/" + invoiceTypeId + "/workflow")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"approver1Id\": " + inv1Id + ", \"approver2Id\": " + inv2Id + "}"))
                .andExpect(status().isOk());

            MvcResult regRes = mockMvc.perform(post("/api/auth/register")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("""
                        {"fullName": "PG Submitter", "email": "pg.sub@approval.local", "password": "PgSubPass123!"}
                        """))
                .andExpect(status().isCreated())
                .andReturn();
            String submitterToken = objectMapper.readTree(regRes.getResponse().getContentAsString())
                .get("accessToken").asText();

            byte[] pdfBytes = "%PDF-1.4\n%PostgreSQL 18.3 E2E Test\n%%EOF\n".getBytes(StandardCharsets.UTF_8);
            MvcResult submitRes = mockMvc.perform(multipart("/api/documents")
                    .file(new MockMultipartFile("file", "pg-invoice.pdf", FileStorageService.MIME_PDF, pdfBytes))
                    .param("title", "PostgreSQL E2E Invoice")
                    .param("documentTypeCode", "INVOICE")
                    .param("description", "Real PostgreSQL locking and persistence verification")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + submitterToken))
                .andExpect(status().isCreated())
                .andReturn();
            Long docId = objectMapper.readTree(submitRes.getResponse().getContentAsString()).get("id").asLong();

            String inv1Token = login("pg.inv1@approval.local", "PgPass123!");
            String inv2Token = login("pg.inv2@approval.local", "PgPass123!");

            MvcResult l1Pending = mockMvc.perform(get("/api/approvals/pending")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + inv1Token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andReturn();
            Long l1TaskId = objectMapper.readTree(l1Pending.getResponse().getContentAsString())
                .get("content").get(0).get("id").asLong();

            mockMvc.perform(post("/api/approvals/" + l1TaskId + "/approve")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + inv1Token)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"comments\": \"PG Level 1 approved\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("IN_REVIEW"));

            MvcResult l2Pending = mockMvc.perform(get("/api/approvals/pending")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + inv2Token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andReturn();
            Long l2TaskId = objectMapper.readTree(l2Pending.getResponse().getContentAsString())
                .get("content").get(0).get("id").asLong();

            mockMvc.perform(post("/api/approvals/" + l2TaskId + "/approve")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + inv2Token)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"comments\": \"PG Level 2 approved\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPROVED"));

            mockMvc.perform(get("/api/documents/" + docId)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + submitterToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPROVED"))
                .andExpect(jsonPath("$.history.length()").value(3));

            mockMvc.perform(get("/api/notifications")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + submitterToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.unreadCount").value(1))
                .andExpect(jsonPath("$.notifications[0].type").value("DOCUMENT_APPROVED"));

            MvcResult dlRes = mockMvc.perform(get("/api/documents/" + docId + "/download")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + submitterToken))
                .andExpect(status().isOk())
                .andReturn();
            assertThat(dlRes.getResponse().getContentAsByteArray()).isEqualTo(pdfBytes);
        } finally {
            cleanTables();
        }
    }

    private void cleanTables() {
        notificationRepository.deleteAllInBatch();
        approvalHistoryRepository.deleteAllInBatch();
        approvalRequestRepository.deleteAllInBatch();
        documentRepository.deleteAllInBatch();
        workflowStepRepository.deleteAllInBatch();
        userRepository.deleteAllInBatch();
    }

    private Long createApprover(String adminToken, String fullName, String email, String password) throws Exception {
        String body = """
            {"fullName": "%s", "email": "%s", "password": "%s", "mustChangePassword": false}
            """.formatted(fullName, email, password);
        MvcResult res = mockMvc.perform(post("/api/admin/approvers")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
            .andExpect(status().isCreated())
            .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).get("id").asLong();
    }

    private String login(String email, String password) throws Exception {
        String body = """
            {"email": "%s", "password": "%s"}
            """.formatted(email, password);
        MvcResult res = mockMvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
            .andExpect(status().isOk())
            .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).get("accessToken").asText();
    }
}
