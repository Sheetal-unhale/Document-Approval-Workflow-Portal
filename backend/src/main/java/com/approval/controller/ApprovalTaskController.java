package com.approval.controller;

import com.approval.config.ApiPaths;
import com.approval.dto.common.PagedResponse;
import com.approval.dto.request.ApprovalDecisionRequest;
import com.approval.dto.response.ApprovalRequestResponse;
import com.approval.dto.response.DocumentResponse;
import com.approval.entity.ApprovalRequestStatus;
import com.approval.service.DocumentWorkflowService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping({
    ApiPaths.API_LEGACY + "/tasks",
    ApiPaths.API_V1 + "/tasks",
    ApiPaths.API_LEGACY + "/approval-requests",
    ApiPaths.API_V1 + "/approval-requests"
})
public class ApprovalTaskController {

    private final DocumentWorkflowService docSvc;

    public ApprovalTaskController(DocumentWorkflowService docSvc) {
        this.docSvc = docSvc;
    }

    @GetMapping({ "", "/assigned" })
    public ResponseEntity<PagedResponse<ApprovalRequestResponse>> getAssignedTasks(
            @RequestParam(required = false) ApprovalRequestStatus status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ResponseEntity.ok(docSvc.listMyAssignedTasks(status, page, size));
    }

    @GetMapping("/{taskId}")
    public ResponseEntity<ApprovalRequestResponse> getTask(@PathVariable Long taskId) {
        return ResponseEntity.ok(docSvc.getAssignedTaskById(taskId));
    }

    @PostMapping("/{taskId}/approve")
    public ResponseEntity<DocumentResponse> approve(
            @PathVariable Long taskId,
            @Valid @RequestBody(required = false) ApprovalDecisionRequest body) {
        return ResponseEntity.ok(docSvc.approveTask(taskId, body));
    }

    @PostMapping("/{taskId}/reject")
    public ResponseEntity<DocumentResponse> reject(
            @PathVariable Long taskId,
            @Valid @RequestBody(required = false) ApprovalDecisionRequest body) {
        return ResponseEntity.ok(docSvc.rejectTask(taskId, body));
    }
}
