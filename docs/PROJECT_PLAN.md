# Project Plan — Document Approval Workflow Portal

## 1. Objective & Scope

The **Document Approval Workflow Portal** provides an auditable, role-isolated internal web application for submitting documents and routing them through independent, database-configured **two-level sequential approval workflows**.

### Core Business Rules
1. Two default document types (`INVOICE` and `PURCHASE_REQUEST`) are seeded without hardcoded approvers or passwords; Admins can add, edit, or deactivate document types at runtime.
2. Each active document type requires **two distinct, active users holding the `APPROVER` role** (`step_order = 1` and `step_order = 2`).
3. Submitting a document snapshots its Level 1 (`PENDING`) and Level 2 (`WAITING`) tasks into `approval_requests`, keeping active submissions isolated from future workflow configuration changes.
4. Level 2 tasks remain invisible and unactionable until Level 1 approves (`PENDING -> IN_REVIEW -> APPROVED`).
5. Rejection at either level requires a non-empty reason, marks the document `REJECTED`, cancels any remaining `WAITING` Level 2 task (`CANCELLED`), and halts the workflow permanently.
6. All actions append immutable records to `approval_history` and emit in-app `notifications`.

### Out of Scope for MVP
- Cloud/production hosting, Kubernetes/Terraform manifests, and CI/CD pipelines.
- External SMTP email providers (in-app notifications persisted in PostgreSQL instead).
- Distributed session/revocation caches or cloud object storage buckets.

---

## 2. User Roles & Security Boundaries

| Role | Primary Capabilities | Strict Guardrails |
|---|---|---|
| **SUBMITTER** | Self-register, upload PDF/DOCX documents, track timeline & history, download own files, view notifications | Cannot view/download other submitters' documents (`403`); cannot access Admin/Approver routes (`403`) |
| **APPROVER** | View assigned pending tasks & completed review history, download authorized documents, approve or reject assigned active tasks, rotate password | Cannot inspect or act on another approver's task (`403`); cannot inspect or skip Level 2 before Level 1 approves (`403`/`409`) |
| **ADMIN** | View org-wide metrics and complete document history, manage approver accounts/passwords/status, manage document types & two-level workflows | Cannot approve or reject tasks merely by holding `ADMIN` role (`403`) |

---

## 3. Architecture & Technical Decisions

- **Spring Boot 3.4.3 + PostgreSQL + Flyway (`V1`–`V4`)**: Normalized relational schema validated cleanly via `hibernate.ddl-auto=validate`.
- **Fail-Fast Environment Configuration**: Zero hardcoded database credentials or JWT secrets in source or `application.yml`; required properties fail at boot if omitted.
- **Stateless Auth + Logout Revocation**: HMAC-SHA256 JWT tokens (`Authorization: Bearer` + `HttpOnly` cookie `approval_token`) + BCrypt password hashing + `TokenBlacklistService`.
- **Concurrency Integrity**: Pessimistic write locks (`SELECT ... FOR UPDATE`) paired with `@Version` optimistic locking on `documents` and `approval_requests` prevent duplicate/concurrent decisions.
- **Safe File Handling**: `.pdf` / `.docx` allowlist with MIME + binary signature / OpenXML ZIP structure checks, random UUID storage outside `frontend/`, path-traversal guards, and transactional rollback file deletion.
- **React 18 + Material UI v6 Frontend**: Responsive sidebar/navbar layout (`AppLayout`), role-protected routes (`ProtectedRoute`), `mustChangePassword` redirect guard, confirm dialogs for approve/reject & user deactivation, and Vite chunked builds.

---

## 4. Delivery Roadmap (Completed Phases 0–15)

| Phase | Milestone | Status |
|---|---|---|
| **0 / 1** | Workspace Inspection & Project Scaffolding (`backend/`, `frontend/`, `docs/`, `.gitignore`) | Done |
| **2** | Local Development Environment Configuration & `.env.example` templates | Done |
| **3** | PostgreSQL Schema, Flyway Migrations (`V1`–`V4`), Seed Reference Data & JPA Entities | Done |
| **4** | Backend Foundations (Auditing, `/api` & `/api/v1` paths, `GlobalExceptionHandler`, OpenAPI) | Done |
| **5** | Public `SUBMITTER` Registration, JWT + Cookie Auth, Login/Logout, Password Rotation | Done |
| **6** | Authorization Rules & Cross-Role / Ownership Isolation (`401`/`403` verification) | Done |
| **7** | Admin Dashboard Metrics, Approver Lifecycle APIs & Demo Approver Bootstrap Seed | Done |
| **8** | Admin Management of Document Types & Distinct Two-Level Approval Workflows | Done |
| **9** | Submitter Dashboard & Transactional Multipart Document Upload / Authorized Download | Done |
| **10** | Approver Dashboard, Task Detail Isolation & Document Review UI | Done |
| **11** | Complete Backend Approval Engine (`PESSIMISTIC_WRITE` + `@Version` Concurrency Tests) | Done |
| **12** | Append-Only Document Tracking History (`@Immutable`) & In-App Notification Feed | Done |
| **13** | React UI Integration Review, Responsive `AppLayout`, Confirmation Dialogs & `must_change_password` UI Enforcement | Done |
| **14** | Full E2E Testing (H2 + Clean PostgreSQL 18.3), Packaging (`mvn clean package`), Frontend Build & Test Report | Done |
| **15** | Final Project Documentation Suite & Command Verification | Done |
