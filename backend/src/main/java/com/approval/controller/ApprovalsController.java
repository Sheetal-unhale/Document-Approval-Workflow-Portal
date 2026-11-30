package com.approval.controller;

import com.approval.config.ApiPaths;
import com.approval.dto.common.PagedResponse;
import com.approval.dto.request.ApprovalDecisionRequest;
import com.approval.dto.response.ApprovalRequestResponse;
import com.approval.dto.response.ApprovalTaskDetailResponse;
import com.approval.dto.response.ApproverDashboardResponse;
import com.approval.dto.response.DocumentResponse;
import com.approval.service.DocumentWorkflowService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping({ApiPaths.API_LEGACY + "/approvals", ApiPaths.API_V1 + "/approvals"})
public class ApprovalsController {

    private final DocumentWorkflowService docSvc;

    public ApprovalsController(DocumentWorkflowService docSvc) {
        this.docSvc = docSvc;
    }

    @GetMapping("/dashboard")
    public ResponseEntity<ApproverDashboardResponse> getDashboard() {
        return ResponseEntity.ok(docSvc.getApproverDashboard());
    }

    @GetMapping("/pending")
    public ResponseEntity<PagedResponse<ApprovalRequestResponse>> getPendingTasks(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ResponseEntity.ok(docSvc.listMyPendingApprovals(page, size));
    }

    @GetMapping("/history")
    public ResponseEntity<PagedResponse<ApprovalRequestResponse>> getHistoryTasks(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ResponseEntity.ok(docSvc.listMyApprovalHistory(page, size));
    }

    @GetMapping("/{id}")
    public ResponseEntity<ApprovalTaskDetailResponse> getApprovalDetail(@PathVariable Long id) {
        return ResponseEntity.ok(docSvc.getAuthorizedApprovalTaskDetail(id));
    }

    @PostMapping("/{id}/approve")
    public ResponseEntity<DocumentResponse> approve(
            @PathVariable Long id,
            @Valid @RequestBody(required = false) ApprovalDecisionRequest body) {
        return ResponseEntity.ok(docSvc.approveTask(id, body));
    }

    @PostMapping("/{id}/reject")
    public ResponseEntity<DocumentResponse> reject(
            @PathVariable Long id,
            @Valid @RequestBody(required = false) ApprovalDecisionRequest body) {
        return ResponseEntity.ok(docSvc.rejectTask(id, body));
    }
}
