-- V6__seed_employee_leave_request_document_type.sql
-- Seed Employee Leave Request document type (workflow approvers configured by Admin via UI/API)

INSERT INTO document_types (code, name, description, is_active, allowed_extensions)
SELECT
    'EMPLOYEE_LEAVE_REQUEST',
    'Employee Leave Request',
    'Employee leave or time-off request requiring sequential two-level approval configured by Admin.',
    TRUE,
    'pdf,docx'
WHERE NOT EXISTS (
    SELECT 1 FROM document_types WHERE code = 'EMPLOYEE_LEAVE_REQUEST'
);
