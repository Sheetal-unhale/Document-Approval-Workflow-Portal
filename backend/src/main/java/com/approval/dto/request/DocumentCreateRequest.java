package com.approval.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

@Schema(description = "Submitter request to create and submit a document for two-step approval")
public record DocumentCreateRequest(
    @NotBlank(message = "Document title is required")
    @Size(min = 2, max = 255, message = "Title must be between 2 and 255 characters")
    String title,

    @Size(max = 5000, message = "Description must not exceed 5000 characters")
    String description,

    @NotBlank(message = "Document type code is required (e.g., INVOICE or PURCHASE_REQUEST)")
    String documentTypeCode,

    @Size(max = 255, message = "Original filename must not exceed 255 characters")
    String originalFilename,

    @Size(max = 120, message = "MIME type must not exceed 120 characters")
    String mimeType,

    @PositiveOrZero(message = "File size must not be negative")
    Long fileSize
) {
}
