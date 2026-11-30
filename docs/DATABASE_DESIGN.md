# Database Design — Document Approval Workflow Portal

The application uses **PostgreSQL** managed by **Flyway** (`classpath:db/migration`, `hibernate.ddl-auto=validate`) with **9 application tables** plus `flyway_schema_history`.

---

## 1. Entity-Relationship Diagram

```mermaid
erDiagram
    roles ||--o{ user_roles : "assigned via"
    users ||--o{ user_roles : "has"
    users ||--o{ workflow_steps : "configured as approver"
    document_types ||--o{ workflow_steps : "defines 2 steps"
    document_types ||--o{ documents : "categorizes"
    users ||--o{ documents : "submits"
    documents ||--o{ approval_requests : "tracks runtime tasks"
    users ||--o{ approval_requests : "assigned to approve"
    documents ||--o{ approval_history : "logs immutable events"
    approval_requests ||--o{ approval_history : "optional step ref"
    users ||--o{ approval_history : "acted by"
    users ||--o{ notifications : "recipient"
    documents ||--o{ notifications : "references"
    approval_requests ||--o{ notifications : "optional task ref"

    roles {
        bigint id PK
        varchar name UK "SUBMITTER | ADMIN | APPROVER"
    }
    users {
        bigint id PK
        varchar full_name
        varchar email UK
        varchar password_hash "BCrypt only"
        boolean is_active
        boolean must_change_password
        timestamptz created_at
        timestamptz updated_at
    }
    user_roles {
        bigint user_id PK,FK
        bigint role_id PK,FK
    }
    document_types {
        bigint id PK
        varchar code UK "INVOICE | PURCHASE_REQUEST | ..."
        varchar name
        varchar description
        boolean is_active
        timestamptz created_at
        timestamptz updated_at
    }
    workflow_steps {
        bigint id PK
        bigint document_type_id FK
        bigint approver_id FK
        integer step_order "1 or 2"
        boolean is_active
    }
    documents {
        bigint id PK
        varchar title
        text description
        bigint document_type_id FK
        bigint submitted_by FK
        varchar original_filename
        varchar stored_filename
        varchar storage_path
        varchar mime_type
        bigint file_size
        varchar status "PENDING | IN_REVIEW | APPROVED | REJECTED"
        bigint version "Optimistic lock (V3)"
        timestamptz submitted_at
        timestamptz updated_at
    }
    approval_requests {
        bigint id PK
        bigint document_id FK
        bigint approver_id FK
        integer step_order "1 or 2"
        varchar status "WAITING | PENDING | APPROVED | REJECTED | CANCELLED"
        timestamptz assigned_at
        timestamptz action_at
        text comments
        bigint version "Optimistic lock (V3)"
    }
    approval_history {
        bigint id PK
        bigint document_id FK
        bigint approval_request_id FK
        bigint action_by FK
        varchar action "SUBMITTED | APPROVED | REJECTED | CANCELLED"
        text comments
        timestamptz action_at
    }
    notifications {
        bigint id PK
        bigint recipient_user_id FK
        bigint document_id FK
        bigint approval_request_id FK
        varchar type "TASK_ASSIGNED | DOCUMENT_APPROVED | DOCUMENT_REJECTED"
        varchar title
        text message
        boolean is_read
        timestamptz created_at
    }
```

---

## 2. Flyway Migrations

| Version | File | Responsibility |
|---|---|---|
| **V1** | `V1__baseline_schema.sql` | Creates the 8 core tables (`roles`, `users`, `user_roles`, `document_types`, `workflow_steps`, `documents`, `approval_requests`, `approval_history`) and 10 performance indexes |
| **V2** | `V2__seed_roles_and_document_types.sql` | Seeds reference roles (`SUBMITTER`, `ADMIN`, `APPROVER`) and initial document types (`INVOICE`, `PURCHASE_REQUEST`); contains zero hardcoded user rows or passwords |
| **V3** | `V3__add_locking_versions.sql` | Adds `version BIGINT NOT NULL DEFAULT 0` to `documents` and `approval_requests` for JPA `@Version` optimistic locking |
| **V4** | `V4__create_notifications_table.sql` | Creates `notifications` table with CHECK constraints on `type` and composite index `(recipient_user_id, is_read, created_at DESC)` |

---

## 3. Table Specifications & Constraints

### Identity & Access (`roles`, `users`, `user_roles`)
- **`roles`**: `id BIGSERIAL PK`, `name VARCHAR(50) NOT NULL UNIQUE` constrained to `('SUBMITTER', 'ADMIN', 'APPROVER')`.
- **`users`**: `id BIGSERIAL PK`, `full_name VARCHAR(150)`, `email VARCHAR(255) UNIQUE`, `password_hash VARCHAR(255)` (BCrypt), `is_active BOOLEAN DEFAULT TRUE`, `must_change_password BOOLEAN DEFAULT FALSE`, `created_at` / `updated_at TIMESTAMPTZ`.
- **`user_roles`**: Composite PK `(user_id, role_id)`, FK `user_id -> users(id) ON DELETE CASCADE`, FK `role_id -> roles(id) ON DELETE RESTRICT`.

### Configurable Workflow Definition (`document_types`, `workflow_steps`)
- **`document_types`**: `id BIGSERIAL PK`, `code VARCHAR(64) UNIQUE`, `name VARCHAR(150)`, `description VARCHAR(500)`, `is_active BOOLEAN DEFAULT TRUE`, timestamps.
- **`workflow_steps`**: `id BIGSERIAL PK`, `document_type_id FK (CASCADE)`, `approver_id FK (RESTRICT)`, `step_order INTEGER`, `is_active BOOLEAN DEFAULT TRUE`.
  - Unique constraint `uq_workflow_steps_doc_type_order (document_type_id, step_order)` prevents duplicate step numbers per document type.
  - Check constraint `chk_workflow_steps_order` enforces `step_order IN (1, 2)`.
  - Service layer (`AdminManagementService`) further enforces that both approvers hold active `APPROVER` accounts and are **two distinct users** (`approver1Id != approver2Id`).

### Runtime Documents & Approval Tasks (`documents`, `approval_requests`)
- **`documents`**: Stores metadata (`title`, `description`, `document_type_id`, `submitted_by`, `original_filename`, `stored_filename` UUID, `storage_path`, `mime_type`, `file_size >= 0`, `status`, `version`, timestamps).
  - Check constraint `chk_documents_status`: `('PENDING', 'IN_REVIEW', 'APPROVED', 'REJECTED')`.
- **`approval_requests`**: Snapshots the two active workflow approvers at submission time so subsequent Admin workflow changes do not reroute in-flight documents.
  - Step 1 starts as `PENDING` (`assigned_at` populated); Step 2 starts as `WAITING` (`assigned_at` set upon Level 1 approval).
  - Unique constraint `uq_approval_requests_doc_step (document_id, step_order)`.
  - Check constraints: `step_order IN (1, 2)` and `status IN ('WAITING', 'PENDING', 'APPROVED', 'REJECTED', 'CANCELLED')`.

### Audit & Notifications (`approval_history`, `notifications`)
- **`approval_history`**: Mapped with Hibernate `@Immutable` for append-only auditability. Records `SUBMITTED`, `APPROVED`, `REJECTED`, and `CANCELLED` actions with actor (`action_by`), optional `approval_request_id` (`ON DELETE SET NULL`), timestamp, and decision comments.
- **`notifications`**: Stores per-user unread/read notifications (`TASK_ASSIGNED`, `DOCUMENT_APPROVED`, `DOCUMENT_REJECTED`) tied to recipient, document, and optional approval request.

---

## 4. Indexing Strategy

| Index Name | Table & Columns | Query Pattern Served |
|---|---|---|
| `idx_user_roles_role_id` | `user_roles(role_id)` | Filtering users by role (`ADMIN` approver queries & KPIs) |
| `idx_workflow_steps_doc_type` | `workflow_steps(document_type_id)` | Loading configured steps per document type on submission |
| `idx_workflow_steps_approver` | `workflow_steps(approver_id)` | Displaying assigned workflow roles in Admin Approver list |
| `idx_documents_doc_type` | `documents(document_type_id)` | Checking document usage and type breakdown |
| `idx_documents_submitted_by` | `documents(submitted_by)` | Submitter "My Documents" list & KPI counts |
| `idx_documents_status` | `documents(status)` | Admin dashboard status aggregations |
| `idx_approval_requests_document` | `approval_requests(document_id)` | Loading step timeline for document details |
| `idx_approval_requests_approver_status` | `approval_requests(approver_id, status)` | Approver pending queue (`PENDING`) and history queries (`APPROVED`, `REJECTED`) |
| `idx_approval_history_document` | `approval_history(document_id)` | Chronological document audit history retrieval |
| `idx_approval_history_action_by` | `approval_history(action_by)` | Actor attribution lookups |
| `idx_notifications_recipient_created` | `notifications(recipient_user_id, is_read, created_at DESC)` | Top unread/recent notification feed per user |
| `idx_notifications_document` | `notifications(document_id)` | Cascading cleanup & notification traceability |

---

## 5. Concurrency & Consistency Controls

When an approver submits `POST /api/approvals/{id}/approve` or `POST /api/approvals/{id}/reject`:
1. The transaction acquires **pessimistic write locks** (`@Lock(LockModeType.PESSIMISTIC_WRITE)` -> `SELECT ... FOR UPDATE`) on the target `approval_request`, parent `document`, and all sibling `approval_requests` for that document.
2. Both `documents.version` and `approval_requests.version` carry JPA `@Version` optimistic locking as defense-in-depth.
3. Database lock exceptions (`OptimisticLockingFailureException`, `PessimisticLockingFailureException`, `CannotAcquireLockException`, `DataIntegrityViolationException`) are mapped to `409 Conflict` by `GlobalExceptionHandler`.
