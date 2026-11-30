package com.approval.dto.response;

public record ApproverDashboardResponse(
    long pendingTasks,
    long approvedTasks,
    long rejectedTasks
) {
}
