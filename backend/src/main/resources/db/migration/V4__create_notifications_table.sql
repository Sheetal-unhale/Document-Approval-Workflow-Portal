-- V4__create_notifications_table.sql
-- In-app notifications for task assignment, document approval, and document rejection

CREATE TABLE notifications (
    id BIGSERIAL PRIMARY KEY,
    recipient_user_id BIGINT NOT NULL,
    document_id BIGINT NOT NULL,
    approval_request_id BIGINT,
    type VARCHAR(48) NOT NULL,
    title VARCHAR(255) NOT NULL,
    message TEXT NOT NULL,
    is_read BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT chk_notifications_type CHECK (type IN ('TASK_ASSIGNED', 'DOCUMENT_APPROVED', 'DOCUMENT_REJECTED')),
    CONSTRAINT fk_notifications_recipient FOREIGN KEY (recipient_user_id) REFERENCES users(id) ON DELETE CASCADE,
    CONSTRAINT fk_notifications_document FOREIGN KEY (document_id) REFERENCES documents(id) ON DELETE CASCADE,
    CONSTRAINT fk_notifications_approval_request FOREIGN KEY (approval_request_id) REFERENCES approval_requests(id) ON DELETE SET NULL
);

CREATE INDEX idx_notifications_recipient_created ON notifications(recipient_user_id, is_read, created_at DESC);
CREATE INDEX idx_notifications_document ON notifications(document_id);
