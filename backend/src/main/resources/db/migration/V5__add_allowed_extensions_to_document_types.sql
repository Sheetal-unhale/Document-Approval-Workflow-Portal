-- V5__add_allowed_extensions_to_document_types.sql
-- Configurable allowed file extensions per document type (defaults to pdf,docx for full backwards compatibility)

ALTER TABLE document_types
    ADD COLUMN allowed_extensions VARCHAR(64) NOT NULL DEFAULT 'pdf,docx';
