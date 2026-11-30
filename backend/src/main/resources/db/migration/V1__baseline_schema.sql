-- V1__baseline_schema.sql
-- Database schema for Document Approval Workflow Portal (8 required tables)

-- 1. roles
CREATE TABLE roles (
    id BIGSERIAL PRIMARY KEY,
    name VARCHAR(50) NOT NULL,
    CONSTRAINT uq_roles_name UNIQUE (name),
    CONSTRAINT chk_roles_name CHECK (name IN ('SUBMITTER', 'ADMIN', 'APPROVER'))
);

-- 2. users
CREATE TABLE users (
    id BIGSERIAL PRIMARY KEY,
    full_name VARCHAR(150) NOT NULL,
    email VARCHAR(255) NOT NULL,
    password_hash VARCHAR(255) NOT NULL,
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    must_change_password BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_users_email UNIQUE (email)
);

-- 3. user_roles (composite primary key)
CREATE TABLE user_roles (
    user_id BIGINT NOT NULL,
    role_id BIGINT NOT NULL,
    CONSTRAINT pk_user_roles PRIMARY KEY (user_id, role_id),
    CONSTRAINT fk_user_roles_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE,
    CONSTRAINT fk_user_roles_role FOREIGN KEY (role_id) REFERENCES roles(id) ON DELETE RESTRICT
);

-- 4. document_types
CREATE TABLE document_types (
    id BIGSERIAL PRIMARY KEY,
    code VARCHAR(64) NOT NULL,
    name VARCHAR(150) NOT NULL,
    description VARCHAR(500),
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_document_types_code UNIQUE (code)
);

-- 5. workflow_steps
CREATE TABLE workflow_steps (
    id BIGSERIAL PRIMARY KEY,
    document_type_id BIGINT NOT NULL,
    approver_id BIGINT NOT NULL,
    step_order INTEGER NOT NULL,
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    CONSTRAINT uq_workflow_steps_doc_type_order UNIQUE (document_type_id, step_order),
    CONSTRAINT chk_workflow_steps_order CHECK (step_order IN (1, 2)),
    CONSTRAINT fk_workflow_steps_doc_type FOREIGN KEY (document_type_id) REFERENCES document_types(id) ON DELETE CASCADE,
    CONSTRAINT fk_workflow_steps_approver FOREIGN KEY (approver_id) REFERENCES users(id) ON DELETE RESTRICT
);

-- 6. documents
CREATE TABLE documents (
    id BIGSERIAL PRIMARY KEY,
    title VARCHAR(255) NOT NULL,
    description TEXT,
    document_type_id BIGINT NOT NULL,
    submitted_by BIGINT NOT NULL,
    original_filename VARCHAR(255) NOT NULL,
    stored_filename VARCHAR(255) NOT NULL,
    storage_path VARCHAR(500) NOT NULL,
    mime_type VARCHAR(120) NOT NULL,
    file_size BIGINT NOT NULL,
    status VARCHAR(32) NOT NULL,
    submitted_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT chk_documents_status CHECK (status IN ('PENDING', 'IN_REVIEW', 'APPROVED', 'REJECTED')),
    CONSTRAINT chk_documents_file_size CHECK (file_size >= 0),
    CONSTRAINT fk_documents_doc_type FOREIGN KEY (document_type_id) REFERENCES document_types(id) ON DELETE RESTRICT,
    CONSTRAINT fk_documents_submitted_by FOREIGN KEY (submitted_by) REFERENCES users(id) ON DELETE RESTRICT
);

-- 7. approval_requests
CREATE TABLE approval_requests (
    id BIGSERIAL PRIMARY KEY,
    document_id BIGINT NOT NULL,
    approver_id BIGINT NOT NULL,
    step_order INTEGER NOT NULL,
    status VARCHAR(32) NOT NULL,
    assigned_at TIMESTAMP WITH TIME ZONE,
    action_at TIMESTAMP WITH TIME ZONE,
    comments TEXT,
    CONSTRAINT uq_approval_requests_doc_step UNIQUE (document_id, step_order),
    CONSTRAINT chk_approval_requests_step_order CHECK (step_order IN (1, 2)),
    CONSTRAINT chk_approval_requests_status CHECK (status IN ('WAITING', 'PENDING', 'APPROVED', 'REJECTED', 'CANCELLED')),
    CONSTRAINT fk_approval_requests_document FOREIGN KEY (document_id) REFERENCES documents(id) ON DELETE CASCADE,
    CONSTRAINT fk_approval_requests_approver FOREIGN KEY (approver_id) REFERENCES users(id) ON DELETE RESTRICT
);

-- 8. approval_history
CREATE TABLE approval_history (
    id BIGSERIAL PRIMARY KEY,
    document_id BIGINT NOT NULL,
    approval_request_id BIGINT,
    action_by BIGINT NOT NULL,
    action VARCHAR(64) NOT NULL,
    comments TEXT,
    action_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_approval_history_document FOREIGN KEY (document_id) REFERENCES documents(id) ON DELETE CASCADE,
    CONSTRAINT fk_approval_history_request FOREIGN KEY (approval_request_id) REFERENCES approval_requests(id) ON DELETE SET NULL,
    CONSTRAINT fk_approval_history_action_by FOREIGN KEY (action_by) REFERENCES users(id) ON DELETE RESTRICT
);

-- Indexes for foreign keys and frequent query patterns
CREATE INDEX idx_user_roles_role_id ON user_roles(role_id);
CREATE INDEX idx_workflow_steps_doc_type ON workflow_steps(document_type_id);
CREATE INDEX idx_workflow_steps_approver ON workflow_steps(approver_id);
CREATE INDEX idx_documents_doc_type ON documents(document_type_id);
CREATE INDEX idx_documents_submitted_by ON documents(submitted_by);
CREATE INDEX idx_documents_status ON documents(status);
CREATE INDEX idx_approval_requests_document ON approval_requests(document_id);
CREATE INDEX idx_approval_requests_approver_status ON approval_requests(approver_id, status);
CREATE INDEX idx_approval_history_document ON approval_history(document_id);
CREATE INDEX idx_approval_history_action_by ON approval_history(action_by);
