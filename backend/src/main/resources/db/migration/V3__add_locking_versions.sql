-- V3__add_locking_versions.sql
-- Add optimistic locking version columns to documents and approval_requests

ALTER TABLE documents
    ADD COLUMN version BIGINT NOT NULL DEFAULT 0;

ALTER TABLE approval_requests
    ADD COLUMN version BIGINT NOT NULL DEFAULT 0;
