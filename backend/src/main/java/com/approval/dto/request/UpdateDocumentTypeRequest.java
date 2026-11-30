package com.approval.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;

@Schema(description = "Admin request payload to update an existing document type")
public record UpdateDocumentTypeRequest(
    @Pattern(regexp = "^[A-Z][A-Z0-9_]*$", message = "Code must contain uppercase letters, digits, or underscores")
    @Size(min = 2, max = 64, message = "Code must be between 2 and 64 characters")
    String code,

    @NotBlank(message = "Document type name is required")
    @Size(min = 2, max = 150, message = "Name must be between 2 and 150 characters")
    String name,

    @Size(max = 500, message = "Description must not exceed 500 characters")
    String description,

    @NotNull(message = "Active status is required")
    Boolean active,

    @Schema(description = "Allowed file extensions for uploads", example = "[\"pdf\"]")
    List<String> allowedExtensions
) {
    public UpdateDocumentTypeRequest(String code, String name, String description, Boolean active) {
        this(code, name, description, active, null);
    }
}
