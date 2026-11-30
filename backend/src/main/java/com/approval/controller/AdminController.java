package com.approval.controller;

import com.approval.config.ApiPaths;
import com.approval.dto.common.PagedResponse;
import com.approval.dto.request.CreateApproverRequest;
import com.approval.dto.request.DocumentTypeRequest;
import com.approval.dto.request.ResetApproverPasswordRequest;
import com.approval.dto.request.UpdateApproverProfileRequest;
import com.approval.dto.request.UpdateDocumentTypeRequest;
import com.approval.dto.request.UpdateUserStatusRequest;
import com.approval.dto.request.WorkflowConfigRequest;
import com.approval.dto.response.AdminDashboardResponse;
import com.approval.dto.response.AdminDocumentTypeResponse;
import com.approval.dto.response.ApproverDetailResponse;
import com.approval.dto.response.DocumentResponse;
import com.approval.dto.response.UserSummaryResponse;
import com.approval.dto.response.WorkflowConfigResponse;
import com.approval.service.AdminManagementService;
import com.approval.service.DocumentWorkflowService;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping({ApiPaths.API_LEGACY + "/admin", ApiPaths.API_V1 + "/admin"})
@PreAuthorize("hasRole('ADMIN')")
public class AdminController {

    private final AdminManagementService adminSvc;
    private final DocumentWorkflowService docSvc;

    public AdminController(AdminManagementService adminSvc, DocumentWorkflowService docSvc) {
        this.adminSvc = adminSvc;
        this.docSvc = docSvc;
    }

    @GetMapping("/dashboard")
    public ResponseEntity<AdminDashboardResponse> getDashboard() {
        return ResponseEntity.ok(adminSvc.getDashboardSummary());
    }

    @PostMapping("/approvers")
    public ResponseEntity<ApproverDetailResponse> provisionApprover(@Valid @RequestBody CreateApproverRequest body) {
        return ResponseEntity.status(HttpStatus.CREATED).body(adminSvc.createApproverAccount(body));
    }

    @GetMapping("/approvers")
    public ResponseEntity<List<ApproverDetailResponse>> getApprovers() {
        return ResponseEntity.ok(adminSvc.listApprovers());
    }

    @PutMapping("/approvers/{approverId}")
    public ResponseEntity<ApproverDetailResponse> updateApproverProfile(
            @PathVariable Long approverId,
            @Valid @RequestBody UpdateApproverProfileRequest body) {
        return ResponseEntity.ok(adminSvc.updateApproverProfile(approverId, body));
    }

    @PatchMapping("/approvers/{approverId}/status")
    public ResponseEntity<ApproverDetailResponse> setApproverStatus(
            @PathVariable Long approverId,
            @Valid @RequestBody UpdateUserStatusRequest body) {
        return ResponseEntity.ok(adminSvc.updateApproverActiveStatus(approverId, body));
    }

    @PostMapping("/approvers/{approverId}/reset-password")
    public ResponseEntity<ApproverDetailResponse> resetApproverPassword(
            @PathVariable Long approverId,
            @Valid @RequestBody ResetApproverPasswordRequest body) {
        return ResponseEntity.ok(adminSvc.resetApproverPassword(approverId, body));
    }

    @GetMapping("/users")
    public ResponseEntity<PagedResponse<UserSummaryResponse>> getUsers(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ResponseEntity.ok(adminSvc.listAllUsers(page, size));
    }

    @PatchMapping("/users/{userId}/status")
    public ResponseEntity<UserSummaryResponse> setAccountStatus(
            @PathVariable Long userId,
            @Valid @RequestBody UpdateUserStatusRequest body) {
        return ResponseEntity.ok(adminSvc.updateUserActiveStatus(userId, body));
    }

    @GetMapping("/document-types")
    public ResponseEntity<List<AdminDocumentTypeResponse>> getDocumentTypes() {
        return ResponseEntity.ok(adminSvc.listAdminDocumentTypes());
    }

    @PostMapping("/document-types")
    public ResponseEntity<AdminDocumentTypeResponse> createDocumentType(
            @Valid @RequestBody DocumentTypeRequest body) {
        return ResponseEntity.status(HttpStatus.CREATED).body(adminSvc.createAdminDocumentType(body));
    }

    @PutMapping("/document-types/{id}")
    public ResponseEntity<AdminDocumentTypeResponse> updateDocumentType(
            @PathVariable Long id,
            @Valid @RequestBody UpdateDocumentTypeRequest body) {
        return ResponseEntity.ok(adminSvc.updateAdminDocumentType(id, body));
    }

    @GetMapping("/document-types/{id}/workflow")
    public ResponseEntity<WorkflowConfigResponse> getDocumentTypeWorkflow(@PathVariable Long id) {
        return ResponseEntity.ok(adminSvc.getWorkflowByDocumentTypeId(id));
    }

    @PutMapping("/document-types/{id}/workflow")
    public ResponseEntity<WorkflowConfigResponse> updateDocumentTypeWorkflow(
            @PathVariable Long id,
            @Valid @RequestBody WorkflowConfigRequest body) {
        return ResponseEntity.ok(adminSvc.configureWorkflowByDocumentTypeId(id, body));
    }

    @GetMapping("/workflow-configs")
    public ResponseEntity<List<WorkflowConfigResponse>> getWorkflowConfigs() {
        return ResponseEntity.ok(adminSvc.listWorkflowConfigs());
    }

    @PutMapping("/workflow-configs/{docTypeCode}")
    public ResponseEntity<WorkflowConfigResponse> saveWorkflowConfig(
            @PathVariable String docTypeCode,
            @Valid @RequestBody WorkflowConfigRequest body) {
        return ResponseEntity.ok(adminSvc.configureTwoStepWorkflow(docTypeCode, body));
    }

    @GetMapping("/documents")
    public ResponseEntity<PagedResponse<DocumentResponse>> getAllDocuments(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ResponseEntity.ok(docSvc.listAllDocumentsForAdmin(page, size));
    }

    @GetMapping("/documents/{documentId}")
    public ResponseEntity<DocumentResponse> getDocumentDetail(@PathVariable Long documentId) {
        return ResponseEntity.ok(docSvc.getDocumentById(documentId));
    }
}
