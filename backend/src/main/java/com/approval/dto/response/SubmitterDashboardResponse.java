package com.approval.dto.response;

import java.util.List;

public record SubmitterDashboardResponse(
    long totalSubmissions,
    long pendingDocuments,
    long approvedDocuments,
    long rejectedDocuments,
    List<DocumentResponse> recentDocuments
) {
}
