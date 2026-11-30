package com.approval.controller;

import com.approval.config.ApiPaths;
import com.approval.dto.common.PagedResponse;
import com.approval.dto.request.DocumentCreateRequest;
import com.approval.dto.response.ApprovalHistoryResponse;
import com.approval.dto.response.DocumentResponse;
import com.approval.dto.response.SubmitterDashboardResponse;
import com.approval.service.DocumentWorkflowService;
import com.approval.service.DocumentWorkflowService.DownloadAttachmentPayload;
import jakarta.validation.Valid;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping({ApiPaths.API_LEGACY + "/documents", ApiPaths.API_V1 + "/documents"})
public class DocumentController {

    private final DocumentWorkflowService docSvc;

    public DocumentController(DocumentWorkflowService docSvc) {
        this.docSvc = docSvc;
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasRole('SUBMITTER')")
    public ResponseEntity<DocumentResponse> uploadAndSubmitDocument(
            @RequestParam("title") String title,
            @RequestParam("documentTypeCode") String documentTypeCode,
            @RequestParam(value = "description", required = false) String description,
            @RequestPart("file") MultipartFile file) {
        DocumentResponse created = docSvc.submitMultipartDocument(title, documentTypeCode, description, file);
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @PutMapping(value = "/{documentId}/resubmit", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasRole('SUBMITTER')")
    public ResponseEntity<DocumentResponse> resubmitRejectedDocument(
            @PathVariable Long documentId,
            @RequestParam("title") String title,
            @RequestParam("documentTypeCode") String documentTypeCode,
            @RequestParam(value = "description", required = false) String description,
            @RequestPart(value = "file", required = false) MultipartFile file) {
        return ResponseEntity.ok(
            docSvc.resubmitRejectedDocument(documentId, title, documentTypeCode, description, file)
        );
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize("hasRole('SUBMITTER')")
    public ResponseEntity<DocumentResponse> createDocument(@Valid @RequestBody DocumentCreateRequest body) {
        return ResponseEntity.status(HttpStatus.CREATED).body(docSvc.submitDocument(body));
    }

    @GetMapping({"/dashboard", "/my/dashboard"})
    @PreAuthorize("hasRole('SUBMITTER')")
    public ResponseEntity<SubmitterDashboardResponse> getSubmitterDashboard() {
        return ResponseEntity.ok(docSvc.getSubmitterDashboard());
    }

    @GetMapping({"", "/my"})
    @PreAuthorize("hasRole('SUBMITTER')")
    public ResponseEntity<PagedResponse<DocumentResponse>> getMyDocuments(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ResponseEntity.ok(docSvc.listMyDocuments(page, size));
    }

    @GetMapping("/{documentId}")
    public ResponseEntity<DocumentResponse> getDocument(@PathVariable Long documentId) {
        return ResponseEntity.ok(docSvc.getDocumentById(documentId));
    }

    @GetMapping("/{documentId}/history")
    public ResponseEntity<List<ApprovalHistoryResponse>> getDocumentHistory(@PathVariable Long documentId) {
        return ResponseEntity.ok(docSvc.getDocumentHistory(documentId));
    }

    @GetMapping("/{documentId}/download")
    public ResponseEntity<Resource> downloadAttachment(@PathVariable Long documentId) {
        DownloadAttachmentPayload payload = docSvc.downloadDocumentAttachment(documentId);
        ContentDisposition disposition = ContentDisposition.attachment()
            .filename(payload.originalFilename(), StandardCharsets.UTF_8)
            .build();

        return ResponseEntity.ok()
            .contentType(MediaType.parseMediaType(payload.mimeType()))
            .contentLength(payload.fileSize())
            .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
            .body(payload.resource());
    }
}
