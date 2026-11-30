package com.approval;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.approval.config.AdminBootstrapRunner;
import com.approval.entity.Document;
import com.approval.repository.DocumentRepository;
import com.approval.service.DocumentWorkflowService;
import com.approval.service.FileStorageService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.transaction.TestTransaction;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class SubmitterDocumentSubmissionIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private AdminBootstrapRunner adminBootstrapRunner;

    @Autowired
    private DocumentRepository documentRepository;

    @Autowired
    private FileStorageService fileStorageService;

    @Autowired
    private DocumentWorkflowService documentWorkflowService;

    private String adminToken;
    private String submitterAToken;
    private Long submitterAId;
    private String submitterBToken;
    private Long submitterBId;
    private String approver1Token;
    private String approver2Token;

    @BeforeEach
    void setUp() throws Exception {
        adminBootstrapRunner.bootstrapAdminIfConfigured(
            "subflow.admin@approval.local",
            "AdminPass123!",
            "Subflow Admin"
        );
        adminBootstrapRunner.bootstrapDemoApproversIfConfigured("DemoApprover123!");

        adminToken = login("subflow.admin@approval.local", "AdminPass123!");
        approver1Token = loginAndRotatePassword("invoice.reviewer@approval.com", "DemoApprover123!", "RotatedSub123!");
        approver2Token = loginAndRotatePassword("invoice.manager@approval.com", "DemoApprover123!", "RotatedSub123!");

        JsonNode subA = register("Alice Submitter", "alice.subflow@approval.local", "AlicePass123!");
        submitterAToken = subA.get("accessToken").asText();
        submitterAId = subA.get("user").get("id").asLong();

        JsonNode subB = register("Bob Submitter", "bob.subflow@approval.local", "BobPass123!");
        submitterBToken = subB.get("accessToken").asText();
        submitterBId = subB.get("user").get("id").asLong();
    }

    @Test
    void multipartPdfAndDocxSubmissionCreatesPendingStep1WaitingStep2HistoryAndDownloadsAuthorized() throws Exception {
        byte[] pdfBytes = "%PDF-1.4\n1 0 obj\n<< /Type /Catalog >>\nendobj\n%%EOF".getBytes(StandardCharsets.UTF_8);
        MockMultipartFile pdfFile = new MockMultipartFile(
            "file",
            "vendor-invoice-q4.pdf",
            FileStorageService.MIME_PDF,
            pdfBytes
        );

        MvcResult pdfRes = mockMvc.perform(multipart("/api/documents")
                .file(pdfFile)
                .param("title", "Q4 Cloud Vendor Invoice")
                .param("documentTypeCode", "INVOICE")
                .param("description", "November hosting charges")
                .param("submittedBy", String.valueOf(submitterBId)) // spoofed submitter ID must be ignored
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + submitterAToken))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.title").value("Q4 Cloud Vendor Invoice"))
            .andExpect(jsonPath("$.documentTypeCode").value("INVOICE"))
            .andExpect(jsonPath("$.submittedById").value(submitterAId))
            .andExpect(jsonPath("$.originalFilename").value("vendor-invoice-q4.pdf"))
            .andExpect(jsonPath("$.mimeType").value(FileStorageService.MIME_PDF))
            .andExpect(jsonPath("$.status").value("PENDING"))
            .andExpect(jsonPath("$.storedFilename").doesNotExist())
            .andExpect(jsonPath("$.storagePath").doesNotExist())
            .andExpect(jsonPath("$.approvalRequests.length()").value(2))
            .andExpect(jsonPath("$.approvalRequests[0].stepOrder").value(1))
            .andExpect(jsonPath("$.approvalRequests[0].status").value("PENDING"))
            .andExpect(jsonPath("$.approvalRequests[0].approverEmail").value("invoice.reviewer@approval.com"))
            .andExpect(jsonPath("$.approvalRequests[1].stepOrder").value(2))
            .andExpect(jsonPath("$.approvalRequests[1].status").value("WAITING"))
            .andExpect(jsonPath("$.approvalRequests[1].approverEmail").value("invoice.manager@approval.com"))
            .andExpect(jsonPath("$.history.length()").value(1))
            .andExpect(jsonPath("$.history[0].action").value("SUBMITTED"))
            .andReturn();

        Long pdfDocId = objectMapper.readTree(pdfRes.getResponse().getContentAsString()).get("id").asLong();

        // Verify stored filename is random UUID on disk and not originalFilename
        Document savedDoc = documentRepository.findById(pdfDocId).orElseThrow();
        assertThat(savedDoc.getStoredFilename()).endsWith(".pdf");
        assertThat(savedDoc.getStoredFilename()).doesNotContain("vendor-invoice-q4");

        // Upload valid DOCX for PURCHASE_REQUEST
        byte[] docxBytes = createValidMinimalDocxBytes();
        MockMultipartFile docxFile = new MockMultipartFile(
            "file",
            "laptops-request.docx",
            FileStorageService.MIME_DOCX,
            docxBytes
        );

        mockMvc.perform(multipart("/api/documents")
                .file(docxFile)
                .param("title", "Engineering Laptops PR")
                .param("documentTypeCode", "PURCHASE_REQUEST")
                .param("description", "5 developer workstations")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + submitterAToken))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.originalFilename").value("laptops-request.docx"))
            .andExpect(jsonPath("$.mimeType").value(FileStorageService.MIME_DOCX));

        // Authorized download by Submitter A, assigned Approver 1, and Admin
        MvcResult downloadRes = mockMvc.perform(get("/api/documents/" + pdfDocId + "/download")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + submitterAToken))
            .andExpect(status().isOk())
            .andExpect(header().string(HttpHeaders.CONTENT_TYPE, FileStorageService.MIME_PDF))
            .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION, containsString("vendor-invoice-q4.pdf")))
            .andReturn();
        assertThat(downloadRes.getResponse().getContentAsByteArray()).isEqualTo(pdfBytes);

        mockMvc.perform(get("/api/documents/" + pdfDocId + "/download")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + approver1Token))
            .andExpect(status().isOk());

        mockMvc.perform(get("/api/documents/" + pdfDocId + "/download")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
            .andExpect(status().isOk());

        // Cleanup test files created
        fileStorageService.deleteQuietly(savedDoc.getStoredFilename());
    }

    @Test
    void enforcesUserIsolationOnListDetailsDashboardAndDownload() throws Exception {
        byte[] pdfBytes = "%PDF-1.4\nSecret Invoice Content\n%%EOF".getBytes(StandardCharsets.UTF_8);
        MockMultipartFile pdfFile = new MockMultipartFile(
            "file",
            "confidential-alice.pdf",
            FileStorageService.MIME_PDF,
            pdfBytes
        );

        MvcResult createdRes = mockMvc.perform(multipart("/api/documents")
                .file(pdfFile)
                .param("title", "Alice Private Invoice")
                .param("documentTypeCode", "INVOICE")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + submitterAToken))
            .andExpect(status().isCreated())
            .andReturn();

        JsonNode docNode = objectMapper.readTree(createdRes.getResponse().getContentAsString());
        Long aliceDocId = docNode.get("id").asLong();
        Long step1Id = docNode.get("approvalRequests").get(0).get("id").asLong();
        Long step2Id = docNode.get("approvalRequests").get(1).get("id").asLong();

        // Approve Alice's invoice through both levels to verify Submitter A dashboard counts
        mockMvc.perform(post("/api/tasks/" + step1Id + "/approve")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + approver1Token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"comments\":\"OK 1\"}"))
            .andExpect(status().isOk());
        mockMvc.perform(post("/api/tasks/" + step2Id + "/approve")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + approver2Token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"comments\":\"OK 2\"}"))
            .andExpect(status().isOk());

        // Submitter A dashboard shows 1 total, 1 approved
        mockMvc.perform(get("/api/documents/my/dashboard")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + submitterAToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalSubmissions").value(1))
            .andExpect(jsonPath("$.approvedDocuments").value(1))
            .andExpect(jsonPath("$.pendingDocuments").value(0))
            .andExpect(jsonPath("$.recentDocuments.length()").value(1));

        // Submitter B dashboard and /my list show 0 documents
        mockMvc.perform(get("/api/documents/my/dashboard")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + submitterBToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalSubmissions").value(0))
            .andExpect(jsonPath("$.recentDocuments.length()").value(0));

        mockMvc.perform(get("/api/documents/my")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + submitterBToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.content.length()").value(0));

        // Submitter B cannot view or download Alice's document -> 403 Forbidden without leaking filename
        MvcResult forbiddenDownload = mockMvc.perform(get("/api/documents/" + aliceDocId + "/download")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + submitterBToken))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.status").value(403))
            .andReturn();
        assertThat(forbiddenDownload.getResponse().getContentAsString()).doesNotContain("confidential-alice.pdf");
    }

    @Test
    void rejectsDisallowedExtensionsSpoofedMagicBytesPathTraversalAndOversizedFiles() throws Exception {
        // 1. Disallowed extension (.exe)
        MockMultipartFile exeFile = new MockMultipartFile(
            "file", "malware.exe", "application/octet-stream", new byte[]{0x4D, 0x5A, 0x01, 0x02});
        mockMvc.perform(multipart("/api/documents")
                .file(exeFile)
                .param("title", "Bad Extension")
                .param("documentTypeCode", "INVOICE")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + submitterAToken))
            .andExpect(status().isBadRequest());

        // 2. Spoofed PDF signature (declared application/pdf + .pdf, but not %PDF magic bytes)
        MockMultipartFile fakePdf = new MockMultipartFile(
            "file", "spoofed.pdf", FileStorageService.MIME_PDF, "<html><script>alert(1)</script></html>".getBytes());
        mockMvc.perform(multipart("/api/documents")
                .file(fakePdf)
                .param("title", "Spoofed PDF")
                .param("documentTypeCode", "INVOICE")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + submitterAToken))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.message", containsString("PDF signature")));

        // 3. Spoofed DOCX signature (valid ZIP header, but missing [Content_Types].xml & word/)
        ByteArrayOutputStream plainZipOut = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(plainZipOut)) {
            zos.putNextEntry(new ZipEntry("random.txt"));
            zos.write("hello".getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
        }
        MockMultipartFile fakeDocx = new MockMultipartFile(
            "file", "not-word.docx", FileStorageService.MIME_DOCX, plainZipOut.toByteArray());
        mockMvc.perform(multipart("/api/documents")
                .file(fakeDocx)
                .param("title", "Fake DOCX")
                .param("documentTypeCode", "INVOICE")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + submitterAToken))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.message", containsString("OpenXML")));

        // 4. Path traversal filename (../../secret.pdf)
        MockMultipartFile traversalFile = new MockMultipartFile(
            "file", "../../secret.pdf", FileStorageService.MIME_PDF, "%PDF-1.4\n%%EOF".getBytes());
        mockMvc.perform(multipart("/api/documents")
                .file(traversalFile)
                .param("title", "Traversal Attempt")
                .param("documentTypeCode", "INVOICE")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + submitterAToken))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.message", containsString("path traversal")));

        // 5. Oversized file (> 2 MB configured in application-test.yml)
        byte[] oversized = new byte[2_200_000];
        oversized[0] = '%';
        oversized[1] = 'P';
        oversized[2] = 'D';
        oversized[3] = 'F';
        MockMultipartFile hugePdf = new MockMultipartFile(
            "file", "huge.pdf", FileStorageService.MIME_PDF, oversized);
        mockMvc.perform(multipart("/api/documents")
                .file(hugePdf)
                .param("title", "Oversized PDF")
                .param("documentTypeCode", "INVOICE")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + submitterAToken))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.message", containsString("exceeds maximum allowed size")));
    }

    @Test
    void cleansUpStoredFileWhenTransactionRollsBack() throws Exception {
        Path uploadDir = fileStorageService.getRootUploadDir();
        long beforeCount;
        try (Stream<Path> files = Files.list(uploadDir)) {
            beforeCount = files.count();
        }

        MockMultipartFile validPdf = new MockMultipartFile(
            "file",
            "rollback-test.pdf",
            FileStorageService.MIME_PDF,
            "%PDF-1.4\nRollback test\n%%EOF".getBytes(StandardCharsets.UTF_8)
        );

        SecurityContextHolder.getContext().setAuthentication(
            new UsernamePasswordAuthenticationToken(
                "alice.subflow@approval.local",
                null,
                List.of(new SimpleGrantedAuthority("ROLE_SUBMITTER"))
            )
        );
        try {
            documentWorkflowService.submitMultipartDocument(
                "Rollback Doc",
                "INVOICE",
                "Force rollback after file write",
                validPdf
            );

            long duringTxCount;
            try (Stream<Path> files = Files.list(uploadDir)) {
                duringTxCount = files.count();
            }
            assertThat(duringTxCount).isEqualTo(beforeCount + 1);

            TestTransaction.flagForRollback();
            TestTransaction.end();
        } finally {
            SecurityContextHolder.clearContext();
        }

        long afterCount;
        try (Stream<Path> files = Files.list(uploadDir)) {
            afterCount = files.count();
        }
        assertThat(afterCount).isEqualTo(beforeCount);
    }

    private byte[] createValidMinimalDocxBytes() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(out)) {
            zos.putNextEntry(new ZipEntry("[Content_Types].xml"));
            zos.write("<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\"/>"
                .getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();

            zos.putNextEntry(new ZipEntry("word/document.xml"));
            zos.write("<w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\"/>"
                .getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
        }
        return out.toByteArray();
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

    private JsonNode register(String fullName, String email, String password) throws Exception {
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
}
