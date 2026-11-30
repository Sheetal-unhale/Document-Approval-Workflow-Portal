package com.approval.service;

import com.approval.dto.common.PagedResponse;
import com.approval.dto.request.DocumentTypeRequest;
import com.approval.dto.response.DocumentTypeResponse;
import com.approval.entity.DocumentType;
import com.approval.exception.ConflictException;
import com.approval.exception.ResourceNotFoundException;
import com.approval.repository.DocumentTypeRepository;
import java.util.List;
import java.util.Locale;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DocumentTypeService {

    private final DocumentTypeRepository documentTypeRepository;

    public DocumentTypeService(DocumentTypeRepository documentTypeRepository) {
        this.documentTypeRepository = documentTypeRepository;
    }

    @Transactional(readOnly = true)
    public PagedResponse<DocumentTypeResponse> listDocumentTypes(int page, int size) {
        Pageable pageable = PageRequest.of(page, size, Sort.by(Sort.Direction.ASC, "code"));
        Page<DocumentType> pageResult = documentTypeRepository.findAll(pageable);
        return PagedResponse.from(pageResult, DocumentTypeResponse::fromEntity);
    }

    @Transactional(readOnly = true)
    public List<DocumentTypeResponse> listActiveDocumentTypes() {
        return documentTypeRepository.findByActiveTrueOrderByCodeAsc().stream()
            .map(DocumentTypeResponse::fromEntity)
            .toList();
    }

    @Transactional(readOnly = true)
    public DocumentTypeResponse getByCode(String code) {
        DocumentType docType = documentTypeRepository.findByCodeIgnoreCase(code)
            .orElseThrow(() -> new ResourceNotFoundException("Document type not found for code: " + code));
        return DocumentTypeResponse.fromEntity(docType);
    }

    @Transactional
    public DocumentTypeResponse createDocumentType(DocumentTypeRequest request) {
        String normalizedCode = request.code().trim().toUpperCase(Locale.ROOT);
        if (documentTypeRepository.findByCodeIgnoreCase(normalizedCode).isPresent()) {
            throw new ConflictException("Document type already exists with code: " + normalizedCode);
        }

        DocumentType entity = new DocumentType();
        entity.setCode(normalizedCode);
        entity.setName(request.name().trim());
        entity.setDescription(request.description() != null ? request.description().trim() : null);
        entity.setActive(request.active() == null || request.active());
        entity.setAllowedExtensions(DocumentType.normalizeAllowedExtensionsCsv(request.allowedExtensions(), "pdf,docx"));

        DocumentType saved = documentTypeRepository.save(entity);
        return DocumentTypeResponse.fromEntity(saved);
    }
}
