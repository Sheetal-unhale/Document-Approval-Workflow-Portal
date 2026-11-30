package com.approval.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;

@Schema(description = "Request payload for creating or validating a document type")
public record DocumentTypeRequest(
    @NotBlank(message = "Document type code is required")
    @Size(min = 2, max = 64, message = "Code must be between 2 and 64 characters")
    @Pattern(regexp = "^[A-Z][A-Z0-9_]*$", message = "Code must contain uppercase letters, digits, or underscores")
    @Schema(description = "Unique uppercase document type code", example = "INVOICE")
    String code,

    @NotBlank(message = "Document type name is required")
    @Size(min = 2, max = 150, message = "Name must be between 2 and 150 characters")
    @Schema(description = "Display name of the document type", example = "Invoice")
    String name,

    @Size(max = 500, message = "Description must not exceed 500 characters")
    @Schema(description = "Optional description of the document type")
    String description,

    @Schema(description = "Whether the document type is active", example = "true")
    Boolean active,

    @Schema(description = "Allowed file extensions for uploads (defaults to pdf, docx)", example = "[\"pdf\", \"docx\"]")
    List<String> allowedExtensions
) {
    public DocumentTypeRequest(String code, String name, String description, Boolean active) {
        this(code, name, description, active, null);
    }
}
