package com.approval.controller;

import com.approval.config.ApiPaths;
import com.approval.dto.common.PagedResponse;
import com.approval.dto.request.DocumentTypeRequest;
import com.approval.dto.response.DocumentTypeResponse;
import com.approval.service.DocumentTypeService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping({ApiPaths.API_V1 + "/document-types", ApiPaths.API_LEGACY + "/document-types"})
@Validated
@Tag(name = "Document Types", description = "Document type catalogue endpoints")
public class DocumentTypeController {

    private final DocumentTypeService documentTypeService;

    public DocumentTypeController(DocumentTypeService documentTypeService) {
        this.documentTypeService = documentTypeService;
    }

    @GetMapping
    @Operation(summary = "List document types with pagination")
    public ResponseEntity<PagedResponse<DocumentTypeResponse>> listDocumentTypes(
            @RequestParam(defaultValue = "0") @Min(value = 0, message = "Page index must not be negative") int page,
            @RequestParam(defaultValue = "20") @Min(value = 1, message = "Page size must be at least 1")
            @Max(value = 100, message = "Page size must not exceed 100") int size) {
        return ResponseEntity.ok(documentTypeService.listDocumentTypes(page, size));
    }

    @GetMapping("/active")
    @Operation(summary = "List active document types for document submission dropdown")
    public ResponseEntity<List<DocumentTypeResponse>> listActiveDocumentTypes() {
        return ResponseEntity.ok(documentTypeService.listActiveDocumentTypes());
    }

    @GetMapping("/{code}")
    @Operation(summary = "Get a document type by its unique code")
    public ResponseEntity<DocumentTypeResponse> getDocumentTypeByCode(@PathVariable String code) {
        return ResponseEntity.ok(documentTypeService.getByCode(code));
    }

    @PostMapping
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Create a new document type (Admin only)")
    public ResponseEntity<DocumentTypeResponse> createDocumentType(
            @Valid @RequestBody DocumentTypeRequest request) {
        DocumentTypeResponse created = documentTypeService.createDocumentType(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }
}
