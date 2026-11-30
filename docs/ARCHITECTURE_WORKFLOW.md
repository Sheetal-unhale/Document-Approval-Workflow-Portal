# High-Level Architecture & Workflow Diagrams — Document Approval Workflow Portal

This document illustrates the complete end-to-end architecture, role boundaries, approval routing, state transitions, and locking sequence of the implemented **Document Approval Workflow Portal**.

---

## 1. High-Level Solution Architecture

```mermaid
flowchart LR
    subgraph Client["React 18 + Material UI v6 SPA (:5173)"]
        Pages["Role Pages (Submitter / Approver / Admin / ChangePassword)"]
        Guard["ProtectedRoute & AuthContext (mustChangePassword + Role Routing)"]
        Http["Axios Client (Bearer JWT + HttpOnly Cookie + 401 Handler)"]
        Pages --> Guard --> Http
    end

    subgraph Api["Spring Boot 3.4.3 Backend (:8081 / :8080)"]
        Sec["Spring Security Filter Chain (JwtAuthenticationFilter + TokenBlacklist + CORS)"]
        Ctrl["REST Controllers (/api & /api/v1)"]
        Svc["Services (Auth, AdminManagement, DocumentWorkflow, FileStorage, Notification)"]
        Boot["AdminBootstrapRunner (Idempotent Admin + 4 Demo Approvers Seed)"]
        Sec --> Ctrl --> Svc
    end

    subgraph Data["Persistence & File Storage"]
        PG["PostgreSQL Database (Flyway V1-V6 | 9 Tables | SELECT FOR UPDATE + @Version)"]
        Disk["Local File Storage (UPLOAD_DIR Outside Web Root | UUID Filenames)"]
    end

    Http -->|"HTTPS / JSON & Multipart"| Sec
    Svc -->|"Spring Data JPA / JDBC"| PG
    Boot -->|"BCrypt Seed on Startup"| PG
    Svc -->|"Extension + MIME + Signature Check"| Disk
```

### Architectural Highlights
- **Role-Protected Frontend**: `AppLayout` renders a responsive permanent/mobile sidebar; `ProtectedRoute` enforces authentication, role checks (`SUBMITTER`, `APPROVER`, `ADMIN`), and first-login `/change-password` redirection.
- **Zero-Trust Backend Guards**: Every endpoint verifies caller identity via `CurrentUserService` (re-checking `is_active` and `must_change_password` from PostgreSQL on sensitive actions).
- **Safe Multipart Storage Pipeline**: `FileStorageService` validates allowed extensions per `document_type` (`.pdf` / `.docx`), declared MIME type, binary signatures (`%PDF` / OpenXML ZIP structure), and stores UUID filenames with transactional rollback cleanup (`TransactionSynchronization`).

---

## 2. Independent Two-Level Approval Workflows (with Edit & Resubmit)

Admins configure two **distinct, active `APPROVER` accounts** and permitted file extensions per document type (`workflow_steps`). Submitting a document snapshots those two steps into `approval_requests`, keeping active requests isolated across document types and immune to later config edits.

```mermaid
flowchart TB
    Submit["Submitter Uploads Document (Validates Active Type & Allowed .extension)"]

    subgraph INV["INVOICE Workflow (Default: Invoice Approver 1 -> Invoice Approver 2)"]
        I1["Level 1: PENDING (Invoice Reviewer)"] -->|"Approve (IN_REVIEW)"| I2["Level 2: PENDING (Invoice Manager)"]
        I2 -->|"Approve"| IApp["APPROVED + Submit Notification"]
        I1 -->|"Reject (Comment Req)"| IRej["REJECTED (Level 2 CANCELLED)"]
        I2 -->|"Reject (Comment Req)"| IRej
    end

    subgraph PR["PURCHASE_REQUEST Workflow (Default: Purchase Approver 1 -> Purchase Approver 2)"]
        P1["Level 1: PENDING (Purchase Reviewer)"] -->|"Approve (IN_REVIEW)"| P2["Level 2: PENDING (Purchase Manager)"]
        P2 -->|"Approve"| PApp["APPROVED + Submit Notification"]
        P1 -->|"Reject (Comment Req)"| PRej["REJECTED (Level 2 CANCELLED)"]
        P2 -->|"Reject (Comment Req)"| PRej
    end

    subgraph ELR["EMPLOYEE_LEAVE_REQUEST Workflow (Configured by Admin in /admin)"]
        E1["Level 1: PENDING (Configured Approver 1)"] -->|"Approve (IN_REVIEW)"| E2["Level 2: PENDING (Configured Approver 2)"]
        E2 -->|"Approve"| EApp["APPROVED + Submit Notification"]
        E1 -->|"Reject (Comment Req)"| ERej["REJECTED (Level 2 CANCELLED)"]
        E2 -->|"Reject (Comment Req)"| ERej
    end

    Submit -->|"code = INVOICE"| I1
    Submit -->|"code = PURCHASE_REQUEST"| P1
    Submit -->|"code = EMPLOYEE_LEAVE_REQUEST"| E1

    IRej -.->|"Submitter Edit & Resubmit (Optional New File)"| I1
    PRej -.->|"Submitter Edit & Resubmit (Optional New File)"| P1
    ERej -.->|"Submitter Edit & Resubmit (Optional New File)"| E1
```

---

## 3. Document Lifecycle State Machine

```mermaid
stateDiagram-v2
    [*] --> PENDING: "SUBMITTED (L1=PENDING, L2=WAITING)"
    PENDING --> IN_REVIEW: "Level 1 APPROVED (L2 becomes PENDING)"
    PENDING --> REJECTED: "Level 1 REJECTED (L2 becomes CANCELLED)"
    IN_REVIEW --> APPROVED: "Level 2 APPROVED (Notify Submitter)"
    IN_REVIEW --> REJECTED: "Level 2 REJECTED (Notify Submitter)"
    REJECTED --> PENDING: "Owner RESUBMITTED (L1=PENDING, L2=WAITING)"
    APPROVED --> [*]
```

---

## 4. End-to-End Request, Concurrency Locking & Audit Sequence

```mermaid
sequenceDiagram
    actor Submitter as Submitter
    participant API as Backend API
    participant DB as PostgreSQL
    participant Store as File Storage
    actor L1 as Level 1 Approver
    actor L2 as Level 2 Approver

    Note over L1,L2: Approvers with must_change_password=true must call POST /auth/change-password first (403 otherwise)

    Submitter->>API: POST /api/documents (Multipart File + Metadata)
    API->>DB: Verify Active Type, Allowed Extensions & 2 Distinct Active Approvers
    API->>Store: Validate MIME/Magic Bytes & Write UUID File
    API->>DB: Save Document (PENDING), Snapshot L1 (PENDING) & L2 (WAITING), Log SUBMITTED, Notify L1
    API-->>Submitter: 201 Created

    L1->>API: POST /api/approvals/{l1Id}/approve
    API->>DB: Acquire Pessimistic Write Locks (SELECT FOR UPDATE) + Verify Version
    API->>DB: Mark L1 APPROVED, Activate L2 PENDING, Set Doc IN_REVIEW, Log History, Notify L2
    API-->>L1: 200 OK (Concurrent/Duplicate Clicks Receive 409 Conflict)

    L2->>API: POST /api/approvals/{l2Id}/approve (or /reject with mandatory comment)
    API->>DB: Lock Row & Document, Verify L1=APPROVED, Update Final Status (APPROVED or REJECTED)
    API->>DB: Append Audit History & Notify Submitter
    API-->>L2: 200 OK

    opt When Document Status is REJECTED
        Submitter->>API: PUT /api/documents/{id}/resubmit (Optional Replacement File)
        API->>DB: Lock Document, Reset L1=PENDING & L2=WAITING, Log RESUBMITTED, Notify L1
        API-->>Submitter: 200 OK (Restarts Sequential Review at Level 1)
    end
```
