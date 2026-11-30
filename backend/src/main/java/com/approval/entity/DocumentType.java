package com.approval.entity;

import com.approval.exception.BadRequestException;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

@Entity
@Table(name = "document_types")
public class DocumentType extends AuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "code", nullable = false, unique = true, length = 64)
    private String code;

    @Column(name = "name", nullable = false, length = 150)
    private String name;

    @Column(name = "description", length = 500)
    private String description;

    @Column(name = "is_active", nullable = false)
    private boolean active = true;

    @Column(name = "allowed_extensions", nullable = false, length = 64)
    private String allowedExtensions = "pdf,docx";

    public DocumentType() {
    }

    public List<String> getAllowedExtensionList() {
        if (allowedExtensions == null || allowedExtensions.isBlank()) {
            return List.of("pdf", "docx");
        }
        List<String> parsed = Arrays.stream(allowedExtensions.split(","))
            .map(s -> s.trim().toLowerCase(Locale.ROOT))
            .filter(s -> !s.isBlank())
            .distinct()
            .toList();
        return parsed.isEmpty() ? List.of("pdf", "docx") : parsed;
    }

    public String getAllowedExtensions() {
        return allowedExtensions;
    }

    public void setAllowedExtensions(String allowedExtensions) {
        this.allowedExtensions = allowedExtensions;
    }

    public static String normalizeAllowedExtensionsCsv(List<String> requested, String fallbackCsv) {
        if (requested == null) {
            return (fallbackCsv != null && !fallbackCsv.isBlank()) ? fallbackCsv : "pdf,docx";
        }
        Set<String> supported = Set.of("pdf", "docx");
        Set<String> normalized = new LinkedHashSet<>();
        for (String item : requested) {
            if (item == null || item.isBlank()) {
                continue;
            }
            String clean = item.trim().toLowerCase(Locale.ROOT);
            if (clean.startsWith(".")) {
                clean = clean.substring(1);
            }
            if (!supported.contains(clean)) {
                throw new BadRequestException("Unsupported extension '" + item + "'. Supported extensions are: pdf, docx");
            }
            normalized.add(clean);
        }
        if (normalized.isEmpty()) {
            throw new BadRequestException("At least one allowed file extension (.pdf or .docx) must be selected");
        }
        return String.join(",", normalized);
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getCode() {
        return code;
    }

    public void setCode(String code) {
        this.code = code;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public boolean isActive() {
        return active;
    }

    public void setActive(boolean active) {
        this.active = active;
    }
}
