package com.approval.service;

import com.approval.exception.BadRequestException;
import com.approval.exception.ResourceNotFoundException;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.core.io.UrlResource;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

@Service
public class FileStorageService {

    public static final String MIME_PDF = "application/pdf";
    public static final String MIME_DOCX =
        "application/vnd.openxmlformats-officedocument.wordprocessingml.document";

    private static final Set<String> ALLOWED_EXTENSIONS = Set.of("pdf", "docx");

    private final Path rootUploadDir;
    private final long maxFileSizeBytes;

    public record StoredFileResult(
        String originalFilename,
        String storedFilename,
        String relativeStoragePath,
        String verifiedMimeType,
        long fileSize
    ) {
    }

    public FileStorageService(
            @Value("${app.storage.upload-dir:./storage/uploads}") String uploadDir,
            @Value("${app.storage.max-file-size-bytes:10485760}") long maxFileSizeBytes) {
        this.rootUploadDir = Paths.get(uploadDir).toAbsolutePath().normalize();
        this.maxFileSizeBytes = maxFileSizeBytes;
        try {
            Files.createDirectories(this.rootUploadDir);
        } catch (IOException ex) {
            throw new IllegalStateException("Unable to initialize document storage directory", ex);
        }
    }

    public StoredFileResult validateAndStore(MultipartFile file) {
        return validateAndStore(file, ALLOWED_EXTENSIONS);
    }

    public StoredFileResult validateAndStore(MultipartFile file, Collection<String> allowedTypeExtensions) {
        if (file == null || file.isEmpty()) {
            throw new BadRequestException("Document attachment file is required");
        }

        if (file.getSize() > maxFileSizeBytes) {
            throw new BadRequestException(
                "Uploaded file exceeds maximum allowed size of " + maxFileSizeBytes + " bytes"
            );
        }

        String rawFilename = file.getOriginalFilename();
        String sanitizedOriginal = sanitizeOriginalFilename(rawFilename);
        String extension = extractExtension(sanitizedOriginal);

        if (!ALLOWED_EXTENSIONS.contains(extension)) {
            throw new BadRequestException("Unsupported file extension. Only PDF and DOCX files are allowed");
        }

        Set<String> effectiveAllowed = normalizeAllowedExtensions(allowedTypeExtensions);
        if (!effectiveAllowed.contains(extension)) {
            String formatted = effectiveAllowed.stream()
                .map(ext -> "." + ext.toUpperCase(Locale.ROOT))
                .collect(Collectors.joining(", "));
            throw new BadRequestException(
                "File extension ." + extension + " is not allowed for this document type. Allowed: " + formatted
            );
        }

        byte[] contentBytes;
        try {
            contentBytes = file.getBytes();
        } catch (IOException ex) {
            throw new BadRequestException("Unable to read uploaded file content");
        }

        if (contentBytes.length == 0) {
            throw new BadRequestException("Uploaded file must not be empty");
        }
        if (contentBytes.length > maxFileSizeBytes) {
            throw new BadRequestException(
                "Uploaded file exceeds maximum allowed size of " + maxFileSizeBytes + " bytes"
            );
        }

        String declaredMime = file.getContentType() != null ? file.getContentType().trim().toLowerCase(Locale.ROOT) : "";
        String verifiedMime = verifyMimeAndSignature(extension, declaredMime, contentBytes);

        String storedFilename = UUID.randomUUID() + "." + extension;
        Path targetPath = resolveSafePath(storedFilename);

        try (InputStream in = new ByteArrayInputStream(contentBytes)) {
            Files.copy(in, targetPath, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to store uploaded file safely", ex);
        }

        return new StoredFileResult(
            sanitizedOriginal,
            storedFilename,
            storedFilename,
            verifiedMime,
            contentBytes.length
        );
    }

    public Resource loadAsResource(String storedFilename) {
        Path filePath = resolveSafePath(storedFilename);
        if (!Files.exists(filePath) || !Files.isRegularFile(filePath)) {
            throw new ResourceNotFoundException("Stored document attachment not found");
        }
        try {
            Resource resource = new UrlResource(filePath.toUri());
            if (!resource.exists() || !resource.isReadable()) {
                throw new ResourceNotFoundException("Stored document attachment is not readable");
            }
            return resource;
        } catch (IOException ex) {
            throw new ResourceNotFoundException("Stored document attachment could not be opened");
        }
    }

    public void deleteQuietly(String storedFilename) {
        if (!StringUtils.hasText(storedFilename)) {
            return;
        }
        try {
            Path target = resolveSafePath(storedFilename);
            Files.deleteIfExists(target);
        } catch (Exception ignored) {
            // Best-effort cleanup on rollback
        }
    }

    public Path getRootUploadDir() {
        return rootUploadDir;
    }

    public String extractNormalizedExtension(String filename) {
        return extractExtension(sanitizeOriginalFilename(filename));
    }

    private Set<String> normalizeAllowedExtensions(Collection<String> raw) {
        if (raw == null || raw.isEmpty()) {
            return ALLOWED_EXTENSIONS;
        }
        Set<String> filtered = new LinkedHashSet<>();
        for (String item : raw) {
            if (item == null) {
                continue;
            }
            String clean = item.trim().toLowerCase(Locale.ROOT);
            if (clean.startsWith(".")) {
                clean = clean.substring(1);
            }
            if (ALLOWED_EXTENSIONS.contains(clean)) {
                filtered.add(clean);
            }
        }
        return filtered.isEmpty() ? ALLOWED_EXTENSIONS : filtered;
    }

    private Path resolveSafePath(String filename) {
        if (!StringUtils.hasText(filename)
                || filename.contains("..")
                || filename.contains("/")
                || filename.contains("\\")
                || filename.indexOf('\0') >= 0) {
            throw new BadRequestException("Invalid storage filename");
        }
        Path resolved = rootUploadDir.resolve(filename).normalize();
        if (!resolved.startsWith(rootUploadDir)) {
            throw new BadRequestException("Path traversal attempt detected");
        }
        return resolved;
    }

    private String sanitizeOriginalFilename(String rawFilename) {
        if (!StringUtils.hasText(rawFilename)) {
            throw new BadRequestException("Original filename is required");
        }
        if (rawFilename.indexOf('\0') >= 0 || rawFilename.contains("..")) {
            throw new BadRequestException("Invalid filename: path traversal characters are not allowed");
        }
        // Strip any client-sent directory prefix (e.g. C:\fakepath\report.pdf)
        String baseName = rawFilename.replace('\\', '/');
        int slashIdx = baseName.lastIndexOf('/');
        if (slashIdx >= 0) {
            baseName = baseName.substring(slashIdx + 1);
        }
        baseName = baseName.trim();
        if (baseName.isEmpty() || baseName.length() > 255) {
            throw new BadRequestException("Filename must be between 1 and 255 characters");
        }
        return baseName;
    }

    private String extractExtension(String filename) {
        int dotIdx = filename.lastIndexOf('.');
        if (dotIdx <= 0 || dotIdx == filename.length() - 1) {
            throw new BadRequestException("File must have a valid extension (.pdf or .docx)");
        }
        return filename.substring(dotIdx + 1).toLowerCase(Locale.ROOT);
    }

    private String verifyMimeAndSignature(String extension, String declaredMime, byte[] bytes) {
        if ("pdf".equals(extension)) {
            if (!MIME_PDF.equals(declaredMime)) {
                throw new BadRequestException("PDF file must have MIME type application/pdf");
            }
            if (bytes.length < 4
                    || bytes[0] != 0x25 // '%'
                    || bytes[1] != 0x50 // 'P'
                    || bytes[2] != 0x44 // 'D'
                    || bytes[3] != 0x46) { // 'F'
                throw new BadRequestException("File content does not match a valid PDF signature");
            }
            return MIME_PDF;
        }

        if ("docx".equals(extension)) {
            if (!MIME_DOCX.equals(declaredMime)) {
                throw new BadRequestException(
                    "DOCX file must have MIME type " + MIME_DOCX
                );
            }
            if (bytes.length < 4
                    || bytes[0] != 0x50 // 'P'
                    || bytes[1] != 0x4B // 'K'
                    || bytes[2] != 0x03
                    || bytes[3] != 0x04) {
                throw new BadRequestException("File content does not match a valid DOCX container signature");
            }
            if (!containsValidDocxStructure(bytes)) {
                throw new BadRequestException("DOCX archive is missing required OpenXML entries");
            }
            return MIME_DOCX;
        }

        throw new BadRequestException("Unsupported file type");
    }

    private boolean containsValidDocxStructure(byte[] bytes) {
        boolean hasContentTypes = false;
        boolean hasWordDir = false;
        try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(bytes))) {
            ZipEntry entry;
            int entriesChecked = 0;
            while ((entry = zis.getNextEntry()) != null && entriesChecked < 200) {
                entriesChecked++;
                String name = entry.getName();
                if (name.contains("..")) {
                    return false;
                }
                if ("[Content_Types].xml".equals(name)) {
                    hasContentTypes = true;
                } else if (name.startsWith("word/")) {
                    hasWordDir = true;
                }
                if (hasContentTypes && hasWordDir) {
                    return true;
                }
            }
        } catch (IOException ex) {
            return false;
        }
        return false;
    }
}
