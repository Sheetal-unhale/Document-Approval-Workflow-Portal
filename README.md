# Document Approval Workflow Portal

A full-stack document submission and sequential two-level approval portal implemented with **Spring Boot 3.4**, **PostgreSQL**, **Flyway**, and **React 18 + Material UI**.

> **Current Environment Scope:** Local development / MVP build. Production cloud infrastructure, external SMTP/email delivery, Redis-backed token revocation, and cloud object storage are not provisioned in this repository.

---

## Documentation Index

| Document | Description |
|---|---|
| [docs/ARCHITECTURE_WORKFLOW.md](docs/ARCHITECTURE_WORKFLOW.md) | High-level solution architecture, multi-workflow routing, state machine, and locking sequence diagrams |
| [docs/PROJECT_PLAN.md](docs/PROJECT_PLAN.md) | System goals, roles, workflow rules, architecture principles, and phased delivery plan |
| [docs/IMPLEMENTATION_STATUS.md](docs/IMPLEMENTATION_STATUS.md) | Phase-by-phase build log (`Phase 0`–`Phase 15`) and verification summary |
| [docs/DATABASE_DESIGN.md](docs/DATABASE_DESIGN.md) | PostgreSQL ER diagram, 9-table schema, constraints, indexes, and locking design |
| [docs/API_GUIDE.md](docs/API_GUIDE.md) | REST endpoint reference, RBAC matrix, request/response schemas, and HTTP status codes |
| [docs/DEMO_SCRIPT.md](docs/DEMO_SCRIPT.md) | Step-by-step live local demonstration script covering both workflows and security checks |
| [docs/PRESENTATION_OUTLINE.md](docs/PRESENTATION_OUTLINE.md) | 3-slide architectural presentation outline (Architecture, DB Design, Dual Workflows) |
| [docs/E2E_TEST_REPORT.md](docs/E2E_TEST_REPORT.md) | Complete end-to-end test execution report (`63/63` backend + PG tests, `11/11` frontend tests) |
| [docs/LOCAL_DEVELOPMENT.md](docs/LOCAL_DEVELOPMENT.md) | Quick local environment setup and clean database notes |

---

## 1. Project Overview

The **Document Approval Workflow Portal** digitizes internal document review for organizations that require independent, audited multi-level sign-off before approval.

Out of the box, the portal ships with two independent document types — **`INVOICE`** (`Invoice`) and **`PURCHASE_REQUEST`** (`Purchase Request`) — each configurable with its own dedicated **two-level sequential approval workflow** (`Level 1 -> Level 2`). Every submission snapshots its two configured approvers into persistent approval tasks, tracks all state transitions in an append-only history log, validates uploaded PDF/DOCX files using MIME + binary signature inspection, and delivers in-app notifications at assignment and final decision milestones.

---

## 2. Features and Roles

The platform enforces strict role separation across three roles stored in PostgreSQL (`SUBMITTER`, `APPROVER`, `ADMIN`):

### `SUBMITTER`
- Public self-registration (`/signup` -> always creates `SUBMITTER` only; privilege escalation fields in requests are ignored).
- KPI dashboard (`Total Submissions`, `Pending`, `Approved`, `Rejected`).
- Multipart document submission (`POST /api/documents`) with active document-type selector and `.pdf` / `.docx` attachment upload with progress indicator.
- Real-time document tracking timeline (`SUBMITTED`, Level 1/2 decisions, comments, actor names, timestamps) and authorized attachment download.
- Strict ownership isolation: Submitters can view, inspect history of, and download **only their own documents** (`403 Forbidden` otherwise).

### `APPROVER`
- Dedicated KPI dashboard (`My Pending Tasks`, `My Approved Tasks`, `My Rejected Tasks`).
- Filtered queues strictly scoped on the backend to the authenticated approver ID (`PENDING` tasks vs. completed review history).
- Independent queues: Invoice approvers never see Purchase Request tasks unless configured; Level 2 approvers **cannot** see, inspect, download, or act on Level 2 tasks until Level 1 approves.
- Document Review UI showing document metadata, attachment download, workflow timeline, prior approver comments, and **Approve / Reject confirmation dialogs** (rejection requires a non-empty comment).
- First-login password rotation enforcement when `mustChangePassword=true`.

### `ADMIN`
- Executive dashboard (`Total Submitters`, `Active Approvers`, `Total Documents`, `Pending`, `Approved`, `Rejected`, `Recent Submissions`) + complete document audit history across all documents.
- **Approver Management**: List approvers and their assigned workflow roles, provision new unique approvers, edit profile details, activate/deactivate accounts (immediately blocking existing JWTs), and reset initial passwords with `mustChangePassword=true`.
- **Document Type & Workflow Configuration**: Create, edit, and activate/deactivate document types; assign Level 1 and Level 2 approvers from active `APPROVER` accounts. Enforces two distinct active approvers per document type and blocks document submissions when a workflow is incomplete or an approver/document type is inactive.
- **Non-Approver Isolation**: `ADMIN` cannot approve or reject tasks merely by holding the `ADMIN` role (`403 Forbidden`).

---

## 3. Technology Stack

| Layer | Technology | Version (from project manifests) |
|---|---|---|
| **Backend Runtime** | Java (`maven.compiler.release` `21`, verified on JDK 25) | `21` bytecode |
| **Backend Framework** | Spring Boot (`spring-boot-starter-parent`) | `3.4.3` |
| **Web & Validation** | Spring Web + Bean Validation (`jakarta.validation`) | Spring Boot `3.4.3` |
| **Persistence** | Spring Data JPA / Hibernate ORM | Spring Boot `3.4.3` |
| **Database** | PostgreSQL (`postgresql` JDBC driver; verified on PostgreSQL `18.3`) | PostgreSQL JDBC managed / PG `18.3` |
| **Migrations** | Flyway Core + `flyway-database-postgresql` | `V1`–`V4` |
| **Security & Auth** | Spring Security + BCrypt + JJWT (`jjwt-api`, `jjwt-impl`, `jjwt-jackson`) | `0.12.6` |
| **API Docs & Ops** | `springdoc-openapi-starter-webmvc-ui` + Spring Boot Actuator | `2.8.5` |
| **Backend Testing** | JUnit 5, Mockito, Spring Security Test, H2 (`test` profile) | Spring Boot `3.4.3` |
| **Frontend Core** | React + React DOM + React Router DOM | `18.3.1` / `6.28.0` |
| **Frontend UI** | Material UI (`@mui/material`, `@mui/icons-material`, Emotion) | `6.4.0` |
| **HTTP Client** | Axios | `1.7.9` |
| **Frontend Tooling** | Vite + Vitest + React Testing Library + JSDOM | Vite `6.x` / Vitest `2.1.x` / RTL `16.2.0` |

---

## 4. Architecture

```mermaid
flowchart LR
    Browser["React 18 + MUI SPA (Vite / :5173)"] -->|"Axios (Bearer JWT + HttpOnly Cookie)"| Security["Spring Security Filter Chain (:8080)"]
    Security -->|"JwtAuthenticationFilter + TokenBlacklistService"| Controllers["REST Controllers (/api & /api/v1)"]
    Controllers -->|"DTO Validation + @PreAuthorize"| Services["Workflow, Admin, Auth & Notification Services"]
    Services -->|"Pessimistic + @Version Locking"| Repositories["Spring Data JPA Repositories"]
    Repositories -->|"JDBC / Flyway V1-V4"| DB["PostgreSQL Database"]
    Services -->|"UUID Filenames + Signature Check"| Storage["Local Upload Storage (UPLOAD_DIR)"]
```

- **Authentication**: Stateless HMAC-SHA256 JWT tokens sent via both `Authorization: Bearer <token>` and an `HttpOnly` `SameSite=Lax` cookie (`approval_token`), backed by `BCryptPasswordEncoder` and an in-memory `TokenBlacklistService` for logout revocation.
- **API Versioning**: All controllers accept both `/api/...` and `/api/v1/...` routes identically.
- **Concurrency Safety**: Task approval and rejection acquire pessimistic write locks (`SELECT ... FOR UPDATE` via `@Lock(LockModeType.PESSIMISTIC_WRITE)`) alongside JPA `@Version` optimistic locking on `documents` and `approval_requests`, ensuring two concurrent approval requests result in exactly one `200 OK` and `409 Conflict` for duplicates.
- **Transactional File Safety**: `POST /api/documents` stores attachments with random UUID filenames outside frontend static paths, registers a Spring `TransactionSynchronization` rollback hook (`deleteQuietly`), and persists document metadata, Level 1 (`PENDING`) and Level 2 (`WAITING`) `approval_requests`, initial `approval_history` (`SUBMITTED`), and `TASK_ASSIGNED` notification atomically.

---

## 5. Folder Structure

```text
c:\project
├── .gitignore
├── README.md
├── backend/
│   ├── .env.example
│   ├── pom.xml
│   └── src/
│       ├── main/
│       │   ├── java/com/approval/
│       │   │   ├── DocumentApprovalApplication.java
│       │   │   ├── config/          # ApiPaths, CorsConfig, JpaAuditingConfig, OpenApiConfig, SecurityConfig, AdminBootstrapRunner, error handlers
│       │   │   ├── controller/      # AuthController, AdminController, DocumentController, DocumentTypeController, ApprovalsController, ApprovalTaskController, NotificationController
│       │   │   ├── dto/             # Request/Response records, PagedResponse, ApiErrorResponse
│       │   │   ├── entity/          # JPA entities + enums (User, Role, DocumentType, WorkflowStep, Document, ApprovalRequest, ApprovalHistory, Notification)
│       │   │   ├── exception/       # Custom exceptions + GlobalExceptionHandler
│       │   │   ├── repository/      # 9 Spring Data JPA repositories (incl. PESSIMISTIC_WRITE queries)
│       │   │   ├── security/        # JwtService, JwtAuthenticationFilter, TokenBlacklistService, CustomUserDetailsService, CustomUserPrincipal, CurrentUserService
│       │   │   └── service/         # AuthService, AdminManagementService, DocumentTypeService, DocumentWorkflowService, FileStorageService, NotificationService
│       │   └── resources/
│       │       ├── application.yml
│       │       └── db/migration/    # V1__baseline_schema.sql .. V4__create_notifications_table.sql
│       └── test/
│           ├── java/com/approval/   # 14 unit, integration, E2E & PostgreSQL verification test classes
│           └── resources/application-test.yml
├── frontend/
│   ├── .env.example
│   ├── index.html
│   ├── package.json
│   ├── vite.config.js
│   └── src/
│       ├── App.jsx, App.test.jsx, main.jsx, setupTests.js, theme.js
│       ├── api/axiosClient.js
│       ├── auth/tokenStorage.js
│       ├── components/              # AppLayout, Navbar, ProtectedRoute, StatusBadge, DocumentTrackingTimeline, NotificationBellMenu, AdminDocumentTypesWorkflowSection
│       ├── config/env.js
│       ├── context/AuthContext.jsx
│       └── pages/                   # LoginPage, SignUpPage, ChangePasswordPage, AdminDashboardPage, SubmitterDashboardPage, ApproverDashboardPage, ApproverReviewPage
└── docs/
    ├── PROJECT_PLAN.md
    ├── IMPLEMENTATION_STATUS.md
    ├── DATABASE_DESIGN.md
    ├── API_GUIDE.md
    ├── DEMO_SCRIPT.md
    ├── PRESENTATION_OUTLINE.md
    ├── E2E_TEST_REPORT.md
    └── LOCAL_DEVELOPMENT.md
```

---

## 6. Database Setup and Migrations

1. Ensure PostgreSQL is running (PostgreSQL 14–18; verified against **PostgreSQL 18.3**).
2. Create an empty database (and dedicated local user if preferred):

```sql
CREATE DATABASE approval_portal;
```

3. Flyway (`spring.flyway.enabled=true`) runs automatically on backend startup with `spring.jpa.hibernate.ddl-auto=validate`:
   - `V1__baseline_schema.sql`: Creates `roles`, `users`, `user_roles`, `document_types`, `workflow_steps`, `documents`, `approval_requests`, `approval_history`, and 10 indexes.
   - `V2__seed_roles_and_document_types.sql`: Seeds roles (`SUBMITTER`, `ADMIN`, `APPROVER`) and document types (`INVOICE`, `PURCHASE_REQUEST`) without hardcoded users or passwords.
   - `V3__add_locking_versions.sql`: Adds optimistic locking `version` columns to `documents` and `approval_requests`.
   - `V4__create_notifications_table.sql`: Creates `notifications` (`TASK_ASSIGNED`, `DOCUMENT_APPROVED`, `DOCUMENT_REJECTED`) and 2 indexes.

> **Clean Database Reset (Local Dev):** Drop and recreate the empty `approval_portal` database (`DROP DATABASE approval_portal;` then `CREATE DATABASE approval_portal;`), delete any test files under `./storage/uploads`, and restart the backend so Flyway re-applies `V1`–`V4` cleanly.

---

## 7. Environment Variables

Configuration is driven cleanly from environment variables defined in [application.yml](backend/src/main/resources/application.yml), [backend/.env.example](backend/.env.example), and [frontend/.env.example](frontend/.env.example). **Never commit `.env` files or real credentials.**

### Backend Environment Variables

| Variable | Required | Default | Purpose |
|---|---|---|---|
| `DB_USERNAME` | **Yes** | — | PostgreSQL username (fails fast if missing) |
| `DB_PASSWORD` | **Yes** | — | PostgreSQL password (fails fast if missing) |
| `JWT_SECRET` | **Yes** | — | HMAC-SHA256 signing key (minimum **32 bytes / 256 bits**) |
| `DB_HOST` | No | `localhost` | PostgreSQL hostname |
| `DB_PORT` | No | `5432` | PostgreSQL port |
| `DB_NAME` | No | `approval_portal` | PostgreSQL database name |
| `SERVER_PORT` | No | `8080` | Spring Boot HTTP server port |
| `FRONTEND_ORIGIN` | No | `http://localhost:5173` | Single allowed CORS origin (no wildcards) |
| `JWT_EXPIRATION_MS` | No | `86400000` | JWT TTL in milliseconds (default 24h) |
| `UPLOAD_DIR` | No | `./storage/uploads` | Local upload folder outside frontend public assets |
| `MAX_UPLOAD_FILE_SIZE` | No | `10MB` | Spring multipart max single file size |
| `MAX_UPLOAD_REQUEST_SIZE` | No | `12MB` | Spring multipart max HTTP request size |
| `MAX_UPLOAD_SIZE_BYTES` | No | `10485760` | Application byte-level file size cap (`FileStorageService`) |
| `ADMIN_EMAIL` | No | `""` | Optional initial Admin email for startup bootstrap |
| `ADMIN_PASSWORD` | No | `""` | Optional initial Admin raw password (BCrypt-hashed on insert) |
| `ADMIN_FULL_NAME` | No | `System Administrator` | Display name for bootstrapped Admin |
| `DEMO_APPROVERS_INITIAL_PASSWORD` | No | `""` | Shared initial password fallback for the 4 dev demo approvers |
| `INVOICE_REVIEWER_PASSWORD` | No | `${DEMO_APPROVERS_INITIAL_PASSWORD}` | Override password for `invoice.reviewer@approval.com` |
| `INVOICE_MANAGER_PASSWORD` | No | `${DEMO_APPROVERS_INITIAL_PASSWORD}` | Override password for `invoice.manager@approval.com` |
| `PURCHASE_REVIEWER_PASSWORD` | No | `${DEMO_APPROVERS_INITIAL_PASSWORD}` | Override password for `purchase.reviewer@approval.com` |
| `PURCHASE_MANAGER_PASSWORD` | No | `${DEMO_APPROVERS_INITIAL_PASSWORD}` | Override password for `purchase.manager@approval.com` |

### Frontend Environment Variables

| Variable | Required | Default | Purpose |
|---|---|---|---|
| `VITE_PORT` | No | `5173` | Vite development server port (`vite.config.js`) |
| `VITE_API_BASE_URL` | No | `http://localhost:8080/api` | Base URL used by `src/api/axiosClient.js` |

---

## 8. Admin Bootstrap Instructions

Public signup only creates `SUBMITTER` accounts. Initial `ADMIN` provisioning runs idempotently through [AdminBootstrapRunner.java](backend/src/main/java/com/approval/config/AdminBootstrapRunner.java) on application startup:

1. Set both `ADMIN_EMAIL` and `ADMIN_PASSWORD` (and optionally `ADMIN_FULL_NAME`) before starting the backend.
2. On startup:
   - If neither user nor env var exists, bootstrap is safely skipped (`Admin bootstrap skipped`).
   - If the email does not exist, a new active `ADMIN` account (`must_change_password=false`) is created with a **BCrypt** password hash.
   - If the email already exists, `ADMIN` role membership is verified without overwriting existing passwords.

---

## 9. Approver Seed / Demo Account Instructions

For local development and evaluation, `AdminBootstrapRunner` can seed four unique demo `APPROVER` accounts when passwords are supplied via environment variables:

| Account Email | Full Name | Default Seeded Workflow Role (when unconfigured) |
|---|---|---|
| `invoice.reviewer@approval.com` | `Invoice Reviewer (Step 1)` | `INVOICE` Level 1 (`step_order = 1`) |
| `invoice.manager@approval.com` | `Invoice Manager (Step 2)` | `INVOICE` Level 2 (`step_order = 2`) |
| `purchase.reviewer@approval.com` | `Purchase Reviewer (Step 1)` | `PURCHASE_REQUEST` Level 1 (`step_order = 1`) |
| `purchase.manager@approval.com` | `Purchase Manager (Step 2)` | `PURCHASE_REQUEST` Level 2 (`step_order = 2`) |

**Security Behavior:**
- Set either individual env vars (`INVOICE_REVIEWER_PASSWORD`, `INVOICE_MANAGER_PASSWORD`, `PURCHASE_REVIEWER_PASSWORD`, `PURCHASE_MANAGER_PASSWORD`) or `DEMO_APPROVERS_INITIAL_PASSWORD` in local dev only.
- All four accounts store **BCrypt hashes only** and are created with **`must_change_password = true`**, so on first login the React app routes them directly to `/change-password` and blocks approver dashboards/task actions until they set a new password.
- Initial passwords are **never returned** by any user or admin API endpoint.
- Default workflow step links are only inserted if `workflow_steps` for that level are not yet configured in the database; runtime task assignment always reads `workflow_steps` dynamically and never hardcodes user IDs.

---

## 10. Backend Setup and Run Commands

All backend Maven commands run from `c:\project\backend`:

### Option A: PowerShell (Windows)

```powershell
cd c:\project\backend

# Set local environment variables (replace placeholder values)
$env:DB_HOST = "localhost"
$env:DB_PORT = "5432"
$env:DB_NAME = "approval_portal"
$env:DB_USERNAME = "postgres"
$env:DB_PASSWORD = "replace_with_local_pg_password"
$env:JWT_SECRET = "replace_with_at_least_32_byte_local_jwt_secret"
$env:FRONTEND_ORIGIN = "http://localhost:5173"

# Optional initial Admin & dev Demo Approvers
$env:ADMIN_EMAIL = "admin@approval.local"
$env:ADMIN_PASSWORD = "replace_with_local_admin_password"
$env:DEMO_APPROVERS_INITIAL_PASSWORD = "replace_with_local_approver_password"

# Run Spring Boot in dev mode
mvn spring-boot:run
```

### Option B: Package & Run Executable JAR

```powershell
cd c:\project\backend
mvn clean package
java -jar target\document-approval-portal-0.0.1-SNAPSHOT.jar
```

Verify backend startup cleanly with the Actuator health endpoint:

```powershell
Invoke-RestMethod http://localhost:8080/actuator/health
```

Expected response includes `"status": "UP"` and PostgreSQL `"db"` status `"UP"`.

---

## 11. Frontend Setup and Run Commands

All frontend npm scripts run from `c:\project\frontend`:

```powershell
cd c:\project\frontend
Copy-Item .env.example .env
npm install
npm run dev
```

Available scripts verified in [frontend/package.json](frontend/package.json):
- `npm run dev` — Starts Vite dev server on `VITE_PORT` (default `http://localhost:5173`).
- `npm run build` — Builds production static bundle into `frontend/dist/`.
- `npm run preview` — Serves the built `dist/` bundle locally for preview.
- `npm test` — Runs the Vitest + React Testing Library test suite (`vitest run`).

---

## 12. File Upload Configuration

Uploaded document attachments are managed by [FileStorageService.java](backend/src/main/java/com/approval/service/FileStorageService.java):

- **Allowed Types**: `.pdf` (`application/pdf`, `%PDF` magic bytes) and `.docx` (`application/vnd.openxmlformats-officedocument.wordprocessingml.document`, `PK\x03\x04` signature + valid ZIP entries `[Content_Types].xml` and `word/`). Invalid extensions (such as `.exe`), spoofed MIME types, empty files, and ZIP traversal entries are rejected with `400 Bad Request`.
- **Size Limits**: Controlled by `MAX_UPLOAD_FILE_SIZE` (`10MB`), `MAX_UPLOAD_REQUEST_SIZE` (`12MB`), and `MAX_UPLOAD_SIZE_BYTES` (`10485760`).
- **Storage Isolation**: Stored under `UPLOAD_DIR` (default `./storage/uploads`, outside `frontend/`) using generated `<UUID>.<ext>` filenames. Local storage paths are never exposed in API responses.
- **Path Traversal & Cleanup**: Strips directory prefixes on original filenames, rejects `..`, `/`, `\`, and null bytes, and automatically deletes newly stored files if the database transaction rolls back (`TransactionSynchronization.afterCompletion`).
- **Authorized Download Only**: `GET /api/documents/{id}/download` streams bytes only after verifying resource authorization (`OWNER` Submitter, `ADMIN`, or assigned `APPROVER` whose task is `PENDING`, `APPROVED`, or `REJECTED` — Level 2 approvers remain blocked while `WAITING` or `CANCELLED`).

---

## 13. API Documentation Link

When the backend is running locally (`SERVER_PORT=8080`):
- **Interactive Swagger UI:** `http://localhost:8080/swagger-ui/index.html` (or `http://localhost:8080/swagger-ui.html`)
- **OpenAPI JSON Spec:** `http://localhost:8080/v3/api-docs`
- **Written API Reference:** [docs/API_GUIDE.md](docs/API_GUIDE.md)

---

## 14. Test Commands

| Suite | Command | Expected Scope |
|---|---|---|
| **Backend Unit Tests** | `mvn -f c:\project\backend\pom.xml test -Dtest=ApprovalUnitTest` | `10` isolated JUnit 5 + Mockito unit tests (`JwtService`, `TokenBlacklistService`, `FileStorageService`, `DocumentWorkflowService`) |
| **Backend E2E Integration Tests (H2)** | `mvn -f c:\project\backend\pom.xml test -Dtest=EndToEndApplicationTest` | Full 12-step `INVOICE` & `PURCHASE_REQUEST` happy paths, L1/L2 rejections, and all 9 security + concurrency checks |
| **Full Backend Suite & JAR Package** | `mvn -f c:\project\backend\pom.xml clean package` | Runs all 13 active test suites (`62` H2 unit/integration tests; skips 2 PG-gated tests unless `VERIFY_REAL_POSTGRES=true`) and packages executable JAR |
| **Real PostgreSQL Verification** | Set `VERIFY_REAL_POSTGRES=true`, `DB_HOST`, `DB_PORT`, `DB_NAME`, `DB_USERNAME`, `DB_PASSWORD`, `JWT_SECRET`, then run `mvn -f c:\project\backend\pom.xml test -Dtest=PostgresEnvConnectionTest` | Runs Flyway `V1`–`V4` against a live PostgreSQL instance and verifies full Invoice workflow + download (`2` tests) |
| **Frontend Test Suite** | `npm --prefix c:\project\frontend test` | `13` Vitest + React Testing Library integration & interceptor tests across 2 test files |
| **Frontend Production Build** | `npm --prefix c:\project\frontend run build` | Builds optimized chunks into `c:\project\frontend\dist` |

---

## 15. Troubleshooting

| Symptom | Likely Cause & Resolution |
|---|---|
| `IllegalArgumentException: JWT_SECRET must be at least 32 bytes` on startup | Ensure `JWT_SECRET` env var is set to at least 32 UTF-8 characters (256 bits). |
| Backend fails to start with placeholder / missing `DB_USERNAME` or `DB_PASSWORD` | Spring Boot intentionally has no default DB credentials in `application.yml`. Export `DB_USERNAME` and `DB_PASSWORD` in your shell before running `mvn spring-boot:run`. |
| Connection refused to PostgreSQL (`localhost:5432`) | Start PostgreSQL service, verify `approval_portal` database exists, and confirm `DB_PORT` matches your instance. |
| Frontend requests fail with CORS errors | Ensure backend `FRONTEND_ORIGIN` matches the exact browser origin (default `http://localhost:5173`, without trailing slash) and `frontend/.env` has `VITE_API_BASE_URL=http://localhost:8080/api`. |
| Approver immediately redirected to `/change-password` on login | Expected for newly seeded demo accounts (`must_change_password=true`). Submit the Change Password form once to unlock `/approver`. |
| Flyway checksum or schema validation failure on local DB | In local dev, reset by dropping/recreating the empty `approval_portal` database rather than editing already-applied `V1`–`V4` scripts. |
| Windows PowerShell says `JAVA_HOME` is invalid or Chocolatey `mvn` permission denied | Set `$env:JAVA_HOME = "C:\Program Files\Java\jdk-25"` (or your JDK path) and invoke `mvn.cmd` directly (for example `& "C:\ProgramData\chocolatey\lib\maven\apache-maven-3.9.16\bin\mvn.cmd" ...`). |

---

## 16. Security Notes and Production Limitations

### Implemented Security Controls
- **Passwords**: Hashed with BCrypt; password hashes and initial passwords are never serialized in API responses.
- **Role & Ownership Enforcement**: `SUBMITTER` self-signup prevents role tampering; `@PreAuthorize` plus service-layer checks block cross-user document inspection (`403`), cross-approver task actions (`403`), pre-activation Level 2 inspection/skipping (`403` / `409`), Admin approvals (`403`), Admin self-deactivation (`400`), and approval/rejection actions by approvers with `must_change_password=true` (`403`).
- **Inactive Account Blocking**: Deactivated users (`is_active=false`) cannot authenticate or use existing JWTs (`401`).
- **Concurrency Safety**: Pessimistic row locks (`SELECT ... FOR UPDATE`) + `@Version` fields prevent double-approvals under concurrent requests (`1×200 OK`, `N×409 Conflict`).
- **Upload Defense**: Server-side UUID filenames, extension allowlist (`.pdf`, `.docx`), MIME + magic-byte/OpenXML validation, and path traversal checks.

### Production Limitations (MVP Scope)
1. **Not Deployed to Production**: Configurations are prepared for local development; TLS termination, HTTPS reverse proxying, secrets manager integration, and managed backups are outside this MVP scope.
2. **In-Memory Token Blacklist**: `TokenBlacklistService` stores logged-out tokens in a JVM `ConcurrentHashMap`. Horizontal multi-node scaling requires moving token revocation to Redis or another shared cache.
3. **`HttpOnly` Cookie Flags**: `AuthController` currently emits cookies with `HttpOnly` + `SameSite=Lax` without `Secure=true` so plain `http://localhost` development works. Production HTTPS deployments should enable `Secure=true`.
4. **Local Disk File Storage**: Attachments reside on the local filesystem (`UPLOAD_DIR`); multi-instance production deployments should migrate `FileStorageService` to S3 / Google Cloud Storage.
5. **UI Test Boundary**: Automated frontend tests (`Vitest`) verify React UI flows against mocked Axios APIs (plus direct Axios interceptor tests) while end-to-end backend/SQL flows are verified via Spring `MockMvc` against H2 and PostgreSQL 18.3; a live headless browser E2E suite (such as Playwright) is not configured yet.
"# Document-Approval-Workflow-Portal" 
