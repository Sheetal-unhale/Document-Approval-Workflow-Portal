package com.approval.dto.response;

import com.approval.entity.RoleName;
import com.approval.entity.User;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

public record ApproverDetailResponse(
    Long id,
    String fullName,
    String email,
    boolean active,
    boolean mustChangePassword,
    Set<RoleName> roles,
    List<String> assignedWorkflowRoles,
    Instant createdAt,
    Instant updatedAt
) {
    public static ApproverDetailResponse fromEntity(User user, List<String> assignedWorkflowRoles) {
        Set<RoleName> roleNames = user.getRoles().stream()
            .map(r -> r.getName())
            .collect(Collectors.toSet());
        return new ApproverDetailResponse(
            user.getId(),
            user.getFullName(),
            user.getEmail(),
            user.isActive(),
            user.isMustChangePassword(),
            roleNames,
            assignedWorkflowRoles,
            user.getCreatedAt(),
            user.getUpdatedAt()
        );
    }
}
