-- V2__seed_roles_and_document_types.sql
-- Seed initial roles and document types (no hardcoded users or passwords)

INSERT INTO roles (name) VALUES ('SUBMITTER');
INSERT INTO roles (name) VALUES ('ADMIN');
INSERT INTO roles (name) VALUES ('APPROVER');

INSERT INTO document_types (code, name, description, is_active)
VALUES (
    'INVOICE',
    'Invoice',
    'Vendor or supplier invoice requiring sequential two-level approval (Invoice Approver 1 then Invoice Approver 2).',
    TRUE
);

INSERT INTO document_types (code, name, description, is_active)
VALUES (
    'PURCHASE_REQUEST',
    'Purchase Request',
    'Internal purchase request requiring sequential two-level approval (Purchase Approver 1 then Purchase Approver 2).',
    TRUE
);
