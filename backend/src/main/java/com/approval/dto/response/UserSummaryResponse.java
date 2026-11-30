package com.approval.dto.response;

import com.approval.entity.RoleName;
import com.approval.entity.User;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.Set;
import java.util.stream.Collectors;

@Schema(description = "Safe user summary response DTO (never exposes password hash)")
public record UserSummaryResponse(
    Long id,
    String fullName,
    String email,
    boolean active,
    boolean mustChangePassword,
    Set<RoleName> roles,
    Instant createdAt,
    Instant updatedAt
) {
    public static UserSummaryResponse fromEntity(User user) {
        Set<RoleName> roleNames = user.getRoles().stream()
            .map(r -> r.getName())
            .collect(Collectors.toSet());
        return new UserSummaryResponse(
            user.getId(),
            user.getFullName(),
            user.getEmail(),
            user.isActive(),
            user.isMustChangePassword(),
            roleNames,
            user.getCreatedAt(),
            user.getUpdatedAt()
        );
    }
}
