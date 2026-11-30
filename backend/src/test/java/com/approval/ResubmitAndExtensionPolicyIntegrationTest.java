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
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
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
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ResubmitAndExtensionPolicyIntegrationTest {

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
    private String submitterAToken;
    private String submitterBToken;
    private String inv1Token;
    private String inv2Token;
    private String pr1Token;
    private String pr2Token;
    private Long invoiceTypeId;
    private Long purchaseTypeId;

    @BeforeEach
    void setUp() throws Exception {
        cleanTables();
        adminBootstrapRunner.bootstrapAdminIfConfigured(
            "resubmit.admin@approval.local", "AdminPass123!", "Resubmit Admin");
        adminBootstrapRunner.bootstrapDemoApproversIfConfigured("InitDemo123!");

        adminToken = login("resubmit.admin@approval.local", "AdminPass123!");
        submitterAToken = registerSubmitter("Sub Alpha", "sub.alpha@approval.local", "Submitter123!");
        submitterBToken = registerSubmitter("Sub Beta", "sub.beta@approval.local", "Submitter123!");

        inv1Token = loginAndRotate("invoice.reviewer@approval.com", "InitDemo123!", "Rotated123!");
        inv2Token = loginAndRotate("invoice.manager@approval.com", "InitDemo123!", "Rotated123!");
        pr1Token = loginAndRotate("purchase.reviewer@approval.com", "InitDemo123!", "Rotated123!");
        pr2Token = loginAndRotate("purchase.manager@approval.com", "InitDemo123!", "Rotated123!");

        MvcResult typesRes = mockMvc.perform(get("/api/admin/document-types")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
            .andExpect(status().isOk())
            .andReturn();
        for (JsonNode node : objectMapper.readTree(typesRes.getResponse().getContentAsString())) {
            if ("INVOICE".equals(node.get("code").asText())) {
                invoiceTypeId = node.get("id").asLong();
            } else if ("PURCHASE_REQUEST".equals(node.get("code").asText())) {
                purchaseTypeId = node.get("id").asLong();
            }
        }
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
        userRepository.deleteAllInBatch();
    }

    @Test
    void enforcesConfiguredExtensionsPerDocumentType() throws Exception {
        // Restrict INVOICE to .pdf only, PURCHASE_REQUEST to .docx only
        mockMvc.perform(put("/api/admin/document-types/" + invoiceTypeId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"name": "Invoice", "description": "PDF invoices only", "active": true, "allowedExtensions": ["pdf"]}
                    """))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.allowedExtensions[0]").value("pdf"))
            .andExpect(jsonPath("$.allowedExtensions.length()").value(1));

        mockMvc.perform(put("/api/admin/document-types/" + purchaseTypeId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"name": "Purchase Request", "description": "DOCX requests only", "active": true, "allowedExtensions": ["docx"]}
                    """))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.allowedExtensions[0]").value("docx"));

        byte[] pdfBytes = "%PDF-1.4\n%Valid invoice pdf\n%%EOF\n".getBytes(StandardCharsets.UTF_8);
        byte[] docxBytes = createMinimalDocx();

        // Uploading .docx to PDF-only INVOICE must be rejected with 400
        mockMvc.perform(multipart("/api/documents")
                .file(new MockMultipartFile("file", "wrong.docx", FileStorageService.MIME_DOCX, docxBytes))
                .param("title", "Docx Invoice")
                .param("documentTypeCode", "INVOICE")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + submitterAToken))
            .andExpect(status().isBadRequest());

        // Uploading .pdf to INVOICE succeeds
        mockMvc.perform(multipart("/api/documents")
                .file(new MockMultipartFile("file", "ok.pdf", FileStorageService.MIME_PDF, pdfBytes))
                .param("title", "Pdf Invoice")
                .param("documentTypeCode", "INVOICE")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + submitterAToken))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.originalFilename").value("ok.pdf"));

        // Uploading .pdf to DOCX-only PURCHASE_REQUEST fails with 400, .docx succeeds with 201
        mockMvc.perform(multipart("/api/documents")
                .file(new MockMultipartFile("file", "wrong.pdf", FileStorageService.MIME_PDF, pdfBytes))
                .param("title", "Pdf PR")
                .param("documentTypeCode", "PURCHASE_REQUEST")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + submitterAToken))
            .andExpect(status().isBadRequest());

        mockMvc.perform(multipart("/api/documents")
                .file(new MockMultipartFile("file", "ok.docx", FileStorageService.MIME_DOCX, docxBytes))
                .param("title", "Docx PR")
                .param("documentTypeCode", "PURCHASE_REQUEST")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + submitterAToken))
            .andExpect(status().isCreated());

        // Reset back cleanly to default pdf,docx
        mockMvc.perform(put("/api/admin/document-types/" + invoiceTypeId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\": \"Invoice\", \"active\": true, \"allowedExtensions\": [\"pdf\", \"docx\"]}"))
            .andExpect(status().isOk());
        mockMvc.perform(put("/api/admin/document-types/" + purchaseTypeId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\": \"Purchase Request\", \"active\": true, \"allowedExtensions\": [\"pdf\", \"docx\"]}"))
            .andExpect(status().isOk());
    }

    @Test
    void rejectedDocumentEditAndResubmitPreservesOrReplacesFileAndReopensWorkflow() throws Exception {
        byte[] originalPdf = "%PDF-1.4\n%Initial draft\n%%EOF\n".getBytes(StandardCharsets.UTF_8);
        MvcResult createRes = mockMvc.perform(multipart("/api/documents")
                .file(new MockMultipartFile("file", "draft-invoice.pdf", FileStorageService.MIME_PDF, originalPdf))
                .param("title", "Draft Vendor Invoice")
                .param("documentTypeCode", "INVOICE")
                .param("description", "Initial amount")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + submitterAToken))
            .andExpect(status().isCreated())
            .andReturn();

        JsonNode createdDoc = objectMapper.readTree(createRes.getResponse().getContentAsString());
        Long docId = createdDoc.get("id").asLong();
        Long l1TaskId = createdDoc.get("approvalRequests").get(0).get("id").asLong();
        Long l2TaskId = createdDoc.get("approvalRequests").get(1).get("id").asLong();

        // Guard: PENDING document cannot be resubmitted (409 Conflict)
        mockMvc.perform(putMultipart("/api/documents/" + docId + "/resubmit")
                .param("title", "Premature Edit")
                .param("documentTypeCode", "INVOICE")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + submitterAToken))
            .andExpect(status().isConflict());

        // Level 1 Approver rejects the document
        mockMvc.perform(post("/api/approvals/" + l1TaskId + "/reject")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + inv1Token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"comments\": \"Missing tax invoice ID\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("REJECTED"))
            .andExpect(jsonPath("$.approvalRequests[1].status").value("CANCELLED"));

        // Guard: Another submitter cannot edit/resubmit Submitter A's document (403 Forbidden)
        mockMvc.perform(putMultipart("/api/documents/" + docId + "/resubmit")
                .param("title", "Hijacked Edit")
                .param("documentTypeCode", "INVOICE")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + submitterBToken))
            .andExpect(status().isForbidden());

        // 1. Submitter A edits & resubmits WITHOUT uploading a new file (keeps original attachment)
        mockMvc.perform(putMultipart("/api/documents/" + docId + "/resubmit")
                .param("title", "Corrected Vendor Invoice")
                .param("documentTypeCode", "INVOICE")
                .param("description", "Added tax invoice ID")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + submitterAToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("PENDING"))
            .andExpect(jsonPath("$.title").value("Corrected Vendor Invoice"))
            .andExpect(jsonPath("$.originalFilename").value("draft-invoice.pdf"))
            .andExpect(jsonPath("$.approvalRequests[0].status").value("PENDING"))
            .andExpect(jsonPath("$.approvalRequests[1].status").value("WAITING"))
            .andExpect(jsonPath("$.history[?(@.action == 'RESUBMITTED')]").isNotEmpty());

        // Level 1 approves -> Level 2 rejects
        mockMvc.perform(post("/api/approvals/" + l1TaskId + "/approve")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + inv1Token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"comments\": \"Tax ID present now\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("IN_REVIEW"));

        mockMvc.perform(post("/api/approvals/" + l2TaskId + "/reject")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + inv2Token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"comments\": \"Need DOCX breakdown instead\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("REJECTED"));

        // 2. Submitter A edits & resubmits WITH a replacement DOCX file -> completes full L1 -> L2 approval
        byte[] replacementDocx = createMinimalDocx();
        mockMvc.perform(putMultipart("/api/documents/" + docId + "/resubmit")
                .file(new MockMultipartFile("file", "revised-invoice.docx", FileStorageService.MIME_DOCX, replacementDocx))
                .param("title", "Final Vendor Invoice")
                .param("documentTypeCode", "INVOICE")
                .param("description", "Attached DOCX breakdown")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + submitterAToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("PENDING"))
            .andExpect(jsonPath("$.originalFilename").value("revised-invoice.docx"));

        mockMvc.perform(post("/api/approvals/" + l1TaskId + "/approve")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + inv1Token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"comments\": \"L1 approved\"}"))
            .andExpect(status().isOk());

        mockMvc.perform(post("/api/approvals/" + l2TaskId + "/approve")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + inv2Token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"comments\": \"L2 approved\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("APPROVED"));

        MvcResult dlRes = mockMvc.perform(get("/api/documents/" + docId + "/download")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + submitterAToken))
            .andExpect(status().isOk())
            .andReturn();
        assertThat(dlRes.getResponse().getContentAsByteArray()).isEqualTo(replacementDocx);
    }

    @Test
    void employeeLeaveRequestBlocksUntilConfiguredThenCompletesTwoLevelWorkflow() throws Exception {
        byte[] pdfBytes = "%PDF-1.4\n%Annual Leave Request\n%%EOF\n".getBytes(StandardCharsets.UTF_8);

        // 1. Verify EMPLOYEE_LEAVE_REQUEST is seeded & active, but submission fails (409) until Admin configures 2 approvers
        mockMvc.perform(get("/api/document-types/EMPLOYEE_LEAVE_REQUEST")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + submitterAToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.name").value("Employee Leave Request"))
            .andExpect(jsonPath("$.active").value(true));

        mockMvc.perform(multipart("/api/documents")
                .file(new MockMultipartFile("file", "leave.pdf", FileStorageService.MIME_PDF, pdfBytes))
                .param("title", "Annual Leave Dec 10-14")
                .param("documentTypeCode", "EMPLOYEE_LEAVE_REQUEST")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + submitterAToken))
            .andExpect(status().isConflict());

        // 2. Admin provisions 2 dedicated Leave approvers and configures EMPLOYEE_LEAVE_REQUEST workflow
        Long leave1Id = objectMapper.readTree(mockMvc.perform(post("/api/admin/approvers")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"fullName": "Leave Lead", "email": "leave.lead@approval.local", "password": "LeavePass123!", "mustChangePassword": false}
                    """))
            .andExpect(status().isCreated())
            .andReturn().getResponse().getContentAsString()).get("id").asLong();

        Long leave2Id = objectMapper.readTree(mockMvc.perform(post("/api/admin/approvers")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"fullName": "HR Manager", "email": "hr.manager@approval.local", "password": "LeavePass123!", "mustChangePassword": false}
                    """))
            .andExpect(status().isCreated())
            .andReturn().getResponse().getContentAsString()).get("id").asLong();

        Long leaveTypeId = null;
        JsonNode allTypes = objectMapper.readTree(mockMvc.perform(get("/api/admin/document-types")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
            .andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString());
        for (JsonNode dt : allTypes) {
            if ("EMPLOYEE_LEAVE_REQUEST".equals(dt.get("code").asText())) {
                leaveTypeId = dt.get("id").asLong();
                break;
            }
        }
        assertThat(leaveTypeId).isNotNull();

        mockMvc.perform(put("/api/admin/document-types/" + leaveTypeId + "/workflow")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"approver1Id\": " + leave1Id + ", \"approver2Id\": " + leave2Id + "}"))
            .andExpect(status().isOk());

        // 3. Submitter submits EMPLOYEE_LEAVE_REQUEST -> isolated to Leave Lead -> HR Manager -> APPROVED
        JsonNode created = objectMapper.readTree(mockMvc.perform(multipart("/api/documents")
                .file(new MockMultipartFile("file", "leave.pdf", FileStorageService.MIME_PDF, pdfBytes))
                .param("title", "Annual Leave Dec 10-14")
                .param("documentTypeCode", "EMPLOYEE_LEAVE_REQUEST")
                .param("description", "Family vacation")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + submitterAToken))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.status").value("PENDING"))
            .andReturn().getResponse().getContentAsString());

        Long docId = created.get("id").asLong();
        Long l1TaskId = created.get("approvalRequests").get(0).get("id").asLong();
        Long l2TaskId = created.get("approvalRequests").get(1).get("id").asLong();

        // Invoice & Purchase approvers must see 0 pending tasks
        mockMvc.perform(get("/api/approvals/pending")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + inv1Token))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(0));
        mockMvc.perform(get("/api/approvals/pending")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + pr1Token))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(0));

        String leave1Token = login("leave.lead@approval.local", "LeavePass123!");
        String leave2Token = login("hr.manager@approval.local", "LeavePass123!");

        mockMvc.perform(post("/api/approvals/" + l1TaskId + "/approve")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + leave1Token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"comments\": \"Coverage arranged\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("IN_REVIEW"));

        mockMvc.perform(post("/api/approvals/" + l2TaskId + "/approve")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + leave2Token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"comments\": \"HR leave balance confirmed\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("APPROVED"));

        mockMvc.perform(get("/api/documents/" + docId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + submitterAToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("APPROVED"))
            .andExpect(jsonPath("$.documentTypeName").value("Employee Leave Request"));
    }

    private MockMultipartHttpServletRequestBuilder putMultipart(String url) {
        MockMultipartHttpServletRequestBuilder builder = multipart(url);
        builder.with(request -> {
            request.setMethod("PUT");
            return request;
        });
        return builder;
    }

    private byte[] createMinimalDocx() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(out)) {
            zos.putNextEntry(new ZipEntry("[Content_Types].xml"));
            zos.write("<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\"/>".getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();

            zos.putNextEntry(new ZipEntry("word/document.xml"));
            zos.write("<w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\"/>".getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
        }
        return out.toByteArray();
    }

    private String registerSubmitter(String fullName, String email, String password) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"fullName": "%s", "email": "%s", "password": "%s"}
                    """.formatted(fullName, email, password)))
            .andExpect(status().isCreated())
            .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).get("accessToken").asText();
    }

    private String login(String email, String password) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"email": "%s", "password": "%s"}
                    """.formatted(email, password)))
            .andExpect(status().isOk())
            .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).get("accessToken").asText();
    }

    private String loginAndRotate(String email, String initialPass, String newPass) throws Exception {
        String tempToken = login(email, initialPass);
        mockMvc.perform(post("/api/auth/change-password")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + tempToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"currentPassword": "%s", "newPassword": "%s"}
                    """.formatted(initialPass, newPass)))
            .andExpect(status().isOk());
        return login(email, newPass);
    }
}
