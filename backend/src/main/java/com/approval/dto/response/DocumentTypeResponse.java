package com.approval.dto.response;

import com.approval.entity.DocumentType;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;

@Schema(description = "Document type response DTO")
public record DocumentTypeResponse(
    Long id,
    String code,
    String name,
    String description,
    boolean active,
    List<String> allowedExtensions,
    Instant createdAt,
    Instant updatedAt
) {
    public static DocumentTypeResponse fromEntity(DocumentType entity) {
        return new DocumentTypeResponse(
            entity.getId(),
            entity.getCode(),
            entity.getName(),
            entity.getDescription(),
            entity.isActive(),
            entity.getAllowedExtensionList(),
            entity.getCreatedAt(),
            entity.getUpdatedAt()
        );
    }
}
