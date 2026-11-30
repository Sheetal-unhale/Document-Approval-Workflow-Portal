package com.approval.dto.response;

import java.util.List;

public record NotificationFeedResponse(
    long unreadCount,
    List<NotificationResponse> notifications
) {
}
