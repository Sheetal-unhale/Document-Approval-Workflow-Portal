# Three-Slide Presentation Outline — Document Approval Workflow Portal

---

## Slide 1: Solution Architecture

### Visual Diagram
```mermaid
flowchart LR
    UI["React 18 + Material UI v6 SPA\n(Vite :5173 | Role-Protected Routes)"] -->|"HTTPS / JSON + Multipart\nBearer JWT & HttpOnly Cookie"| Sec["Spring Security Filter Chain\n(Stateless JWT + BCrypt + Blacklist)"]
    Sec -->|"Authorized Controllers\n(/api & /api/v1)"| Svc["Business & Approval Engine\n(Pessimistic + Optimistic Locks)"]
    Svc -->|"Spring Data JPA / Flyway V1-V4"| PG["PostgreSQL Database\n(Normalized 9-Table Schema)"]
    Svc -->|"MIME + Signature Check\nRandom UUID Storage"| Disk["Local File Store\n(UPLOAD_DIR Outside Web Root)"]
```

### Key Talking Points
- **Full-Stack Separation**: React 18 SPA (Material UI v6, Axios, React Router v6) communicates over stateless REST endpoints (`/api` & `/api/v1`) documented via OpenAPI / Swagger UI.
- **Zero-Trust Authorization**: Public registration creates `SUBMITTER` only; `@PreAuthorize` + service-level resource guards isolate user documents, approver tasks, file downloads, and Admin actions.
- **Secure File Pipeline**: Enforces `.pdf` / `.docx` allowlist with binary magic-byte / OOXML ZIP inspection, UUID filenames outside `frontend/`, and transactional rollback file cleanup.
- **Fail-Fast Configuration**: Database credentials, `JWT_SECRET` (minimum 256-bit), and optional Admin/Demo seeds are strictly environment-driven with zero hardcoded secrets.

---

## Slide 2: Database Design

### Visual Diagram
```mermaid
erDiagram
    roles ||--o{ user_roles : grants
    users ||--o{ user_roles : holds
    document_types ||--o{ workflow_steps : configures
    users ||--o{ workflow_steps : "Level 1 or 2"
    document_types ||--o{ documents : types
    users ||--o{ documents : submits
    documents ||--o{ approval_requests : "snapshots 2 steps"
    documents ||--o{ approval_history : "append-only log"
    documents ||--o{ notifications : triggers
```

### Key Talking Points
- **9 Normalized PostgreSQL Tables** managed cleanly by **Flyway (`V1`–`V4`)** and validated at boot (`ddl-auto: validate`).
- **Config vs. Runtime Snapshot**: `workflow_steps` defines active Level 1 & Level 2 approvers per `document_type`; on submission, `approval_requests` snapshots both approvers so future admin edits never break in-flight documents.
- **Concurrency Protection**: `documents` and `approval_requests` combine PostgreSQL `SELECT ... FOR UPDATE` pessimistic write locks with `@Version` optimistic locking (`V3`) so concurrent clicks allow exactly one decision (`409 Conflict` for races).
- **Immutable Audit Trail & Alerts**: `@Immutable` `approval_history` logs every `SUBMITTED`, `APPROVED`, `REJECTED`, and `CANCELLED` transition, while `notifications` (`V4`) delivers per-user in-app task & decision alerts.

---

## Slide 3: Two Independent Two-Level Approval Workflows

### Visual Diagram
```mermaid
flowchart TB
    subgraph INV["INVOICE Workflow (PDF / DOCX)"]
        I0["Submitter Uploads\nDocument (PENDING)"] --> I1["Invoice Approver 1\n(Level 1 PENDING)"]
        I1 -->|"Approve (IN_REVIEW)"| I2["Invoice Approver 2\n(Level 2 PENDING)"]
        I2 -->|"Approve"| IOK["APPROVED + Notification"]
        I1 -->|"Reject (Comment Req)"| IREJ["REJECTED (L2 CANCELLED)"]
        I2 -->|"Reject (Comment Req)"| IREJ
    end

    subgraph PR["PURCHASE_REQUEST Workflow (PDF / DOCX)"]
        P0["Submitter Uploads\nDocument (PENDING)"] --> P1["Purchase Approver 1\n(Level 1 PENDING)"]
        P1 -->|"Approve (IN_REVIEW)"| P2["Purchase Approver 2\n(Level 2 PENDING)"]
        P2 -->|"Approve"| POK["APPROVED + Notification"]
        P1 -->|"Reject (Comment Req)"| PREJ["REJECTED (L2 CANCELLED)"]
        P2 -->|"Reject (Comment Req)"| PREJ
    end
```

### Key Talking Points
- **Dynamic DB-Driven Routing**: Admins configure two distinct, active `APPROVER` users for each document type (`INVOICE`, `PURCHASE_REQUEST`, or custom types) with no hardcoded IDs in business logic.
- **Strict Sequential Gating**: Level 2 starts as `WAITING` — hidden and unactionable (`403` view / `409` action) until Level 1 approves (`IN_REVIEW`).
- **Fail-Safe Rejection**: Rejecting at either level requires a justification comment, stops the workflow (`REJECTED`), automatically marks any remaining `WAITING` step `CANCELLED`, and notifies the submitter.
- **Cross-Queue Isolation**: Invoice tasks never leak to Purchase Request approvers, Admins cannot bypass approval queues, and only authorized stakeholders can inspect history or download files.
