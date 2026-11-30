package com.approval.dto.response;

import java.util.List;

public record AdminDashboardResponse(
    long totalSubmitters,
    long activeApprovers,
    long totalDocuments,
    long pendingDocuments,
    long approvedDocuments,
    long rejectedDocuments,
    List<DocumentResponse> recentSubmissions
) {
}
