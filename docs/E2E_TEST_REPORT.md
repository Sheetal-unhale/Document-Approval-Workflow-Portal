# End-to-End Test Report — Document Approval Workflow Portal

**Execution Date:** 2026-11-30  
**Target Workspace:** `c:\project`

---

## 1. Executive Summary

| Verification Suite | Scope | Command Run | Observed Result | Status |
|---|---|---|---|---|
| **Backend Unit Tests** | Isolated JUnit 5 + Mockito (`JwtService`, `TokenBlacklistService`, `FileStorageService`, `DocumentWorkflowService`) | `mvn -o -f c:\project\backend\pom.xml clean package` (`ApprovalUnitTest`) | `ApprovalUnitTest`: `10` run, `0` failed, `0` skipped | **PASS** |
| **Backend Integration & E2E Tests (H2 Test Profile)** | All 13 active test classes including `EndToEndApplicationTest` (12-step happy path, L1/L2 rejections, all 9 security/concurrency tests + `mustChangePassword` API guard) | `mvn -o -f c:\project\backend\pom.xml clean package` | `62` active tests run (`64` total incl. `2` PostgreSQL-gated tests), `0` failed, `0` errors | **PASS** |
| **Clean PostgreSQL 18.3 Flyway + E2E Verification** | Empty PostgreSQL 18.3 cluster initialized via `initdb`, fresh `approval_portal` DB, Flyway `V1`–`V4` migrations, and live Invoice L1->L2 workflow + PDF download | `VERIFY_REAL_POSTGRES=true` + `mvn -o -f c:\project\backend\pom.xml test -Dtest=PostgresEnvConnectionTest` | `PostgresEnvConnectionTest`: `2` run, `0` failed, `0` skipped (`13.31 s`) | **PASS** |
| **Frontend Test Suite** | Vitest + React Testing Library (`AuthContext`, `ProtectedRoute`, Admin/Submitter/Approver dashboards, review dialogs, `must_change_password`, notifications, `axiosClient` 401 interceptor) | `npm --prefix c:\project\frontend test` | `2` test files passed, `13/13` tests passed (`23.99 s`) | **PASS** |
| **Frontend Production Build** | Vite 6 production bundle + chunking (`react-vendor`, `axios`, `mui`, `index`) | `npm --prefix c:\project\frontend run build` | `996` modules transformed, built in `14.69 s`, `0` errors | **PASS** |
| **Backend Package / Executable Build** | Full Spring Boot fat JAR packaging after clean + test phases | `mvn -o -f c:\project\backend\pom.xml clean package` | Produced `backend/target/document-approval-portal-0.0.1-SNAPSHOT.jar` (`65,931,128` bytes) | **PASS** |

---

## 2. Clean Database Reset Procedure

### Automated Integration & E2E Reset (`EndToEndApplicationTest` / Test Suite)
- Every integration/E2E test method starts from a known clean state via `cleanTables()` executed in `@BeforeEach` and `@AfterEach`:
  - `notificationRepository.deleteAllInBatch()`
  - `approvalHistoryRepository.deleteAllInBatch()`
  - `approvalRequestRepository.deleteAllInBatch()`
  - `documentRepository.deleteAllInBatch()`
  - `workflowStepRepository.deleteAllInBatch()`
  - `userRepository.deleteAllInBatch()`
- Flyway migrations (`V1`–`V4`) preserve baseline seeded reference rows in `roles` (`SUBMITTER`, `ADMIN`, `APPROVER`) and `document_types` (`INVOICE`, `PURCHASE_REQUEST`).

### Clean PostgreSQL 18.3 Verification Procedure (Executed & Verified)
1. Initialize an isolated clean cluster (`c:\project\.pgdata`):
   `initdb.exe -D "c:\project\.pgdata" -U postgres -E UTF8 --auth=trust --no-instructions`
2. Start PostgreSQL 18.3 on port `5433` and create an empty database:
   `psql.exe -h 127.0.0.1 -p 5433 -U postgres -d postgres -c "CREATE DATABASE approval_portal;"`
3. Run `PostgresEnvConnectionTest` with `VERIFY_REAL_POSTGRES=true`, allowing Flyway `V1`–`V4` to migrate the empty database from scratch and executing the live workflow against PostgreSQL 18.3.
4. Stop PostgreSQL cleanly (`pg_ctl.exe -D "c:\project\.pgdata" stop -m fast`) and remove the temporary `.pgdata` directory.

---

## 3. Happy Path Verification (12 Steps — `INVOICE` & `PURCHASE_REQUEST`)

Verified in `EndToEndApplicationTest.happyPath_invoiceAndPurchaseRequestFullTwelveStepWorkflow()` (and `PostgresEnvConnectionTest.endToEndInvoiceWorkflowPersistsAndDownloadsOnRealPostgreSql()` for real PostgreSQL 18.3):

| Step | Scenario | Result |
|---|---|---|
| 1 | Admin logs in (`POST /api/auth/login`) and receives `ADMIN` JWT | **PASS** |
| 2 | Admin creates 4 unique approvers (`POST /api/admin/approvers`, verified unique IDs, no password leakage, and tested first-login password change via `POST /api/auth/change-password`) | **PASS** |
| 3 | Admin configures `INVOICE` workflow: `Invoice Approver 1` (L1) -> `Invoice Approver 2` (L2) via `PUT /api/admin/document-types/{id}/workflow` | **PASS** |
| 4 | Admin configures `PURCHASE_REQUEST` workflow: `Purchase Approver 1` (L1) -> `Purchase Approver 2` (L2) via `PUT /api/admin/document-types/{id}/workflow` | **PASS** |
| 5 | New Submitter registers (`POST /api/auth/register`) and receives `SUBMITTER` role only | **PASS** |
| 6 | Submitter logs in and submits an `INVOICE` via multipart `POST /api/documents` (`application/pdf`) | **PASS** |
| 7 | Only `Invoice Approver 1` receives 1 pending task (`GET /api/approvals/pending`); the other 3 approvers see `0` | **PASS** |
| 8 | `Invoice Approver 1` inspects task, downloads PDF attachment (`GET /api/documents/{id}/download`), and approves (`POST /api/approvals/{id}/approve`) -> document status `IN_REVIEW` | **PASS** |
| 9 | `Invoice Approver 2` now receives Level 2 task (`stepOrder = 2`); `Invoice Approver 1` pending queue becomes `0` | **PASS** |
| 10 | `Invoice Approver 2` approves (`POST /api/approvals/{id}/approve`) -> document status `APPROVED` | **PASS** |
| 11 | Submitter retrieves `GET /api/documents/{id}`, `/history`, and `/notifications`: sees `APPROVED`, 3 history entries (`SUBMITTED`, `APPROVED`, `APPROVED`), and `DOCUMENT_APPROVED` notification | **PASS** |
| 12 | Same end-to-end flow repeated for `PURCHASE_REQUEST` (`application/vnd.openxmlformats-officedocument.wordprocessingml.document` `.docx`) with `Purchase Approver 1 -> Purchase Approver 2`: `APPROVED` | **PASS** |

---

## 4. Rejection Workflow Verification (Both Levels × Both Document Types)

Verified in `EndToEndApplicationTest.rejectionFlow_bothLevelsForInvoiceAndPurchaseRequest()` (and `ApprovalEngineIntegrationTest`):

| Case | Scenario | Observed Behavior | Status |
|---|---|---|---|
| Blank/missing reject comment | `POST /api/approvals/{id}/reject` with whitespace comment | Rejected with `400 Bad Request` | **PASS** |
| `INVOICE` Level 1 Reject | `Invoice Approver 1` rejects with comment | Document `REJECTED`, L1 `REJECTED`, L2 `CANCELLED`, L2 approver sees `0` pending tasks | **PASS** |
| `INVOICE` Level 2 Reject | L1 approves, then `Invoice Approver 2` rejects | Document `REJECTED`, L1 `APPROVED`, L2 `REJECTED` | **PASS** |
| `PURCHASE_REQUEST` Level 1 Reject | `Purchase Approver 1` rejects with comment | Document `REJECTED`, L1 `REJECTED`, L2 `CANCELLED`, L2 approver sees `0` pending tasks | **PASS** |
| `PURCHASE_REQUEST` Level 2 Reject | L1 approves, then `Purchase Approver 2` rejects | Document `REJECTED`, L1 `APPROVED`, L2 `REJECTED` | **PASS** |

---

## 5. Security & Concurrency Tests

Verified across `EndToEndApplicationTest.securityAndConcurrencyControls_allNineRequirementsEnforced()` (plus dedicated integration classes `AuthorizationRulesIntegrationTest`, `ApprovalEngineIntegrationTest`, `SubmitterDocumentSubmissionIntegrationTest`):

| # | Security Requirement | Observed HTTP / Behavioral Check | Status |
|---|---|---|---|
| 1 | Public user cannot create `ADMIN` / `APPROVER` | `POST /api/auth/register` with `"role": "ADMIN"` and `"roles": ["ADMIN", "APPROVER"]` assigns only `SUBMITTER`; `/api/admin/**` returns `403` | **PASS** |
| 2 | Submitter cannot access another submitter's document | Submitter B calling `GET /api/documents/{id}` and `/history` receives `403` | **PASS** |
| 3 | Approver cannot access another approver's task | `Purchase Approver 1` calling `GET` or `POST /approve` on Invoice L1 task receives `403` | **PASS** |
| 4 | Approver cannot skip Level 1 | `Invoice Approver 2` calling `GET /api/approvals/{l2Id}` receives `403`, calling `POST /api/approvals/{l2Id}/approve` before L1 approval receives `409 Conflict` | **PASS** |
| 5 | Admin cannot approve merely by having `ADMIN` role | Admin calling `POST /api/approvals/{l1Id}/approve` receives `403` | **PASS** |
| 6 | Inactive users cannot act | After `PATCH /api/admin/users/{id}/status` (`active=false`), existing JWT returns `401` and subsequent login returns `401` | **PASS** |
| 7 | Unauthorized file download is blocked | Other submitter, unassigned approver, and pre-activation L2 approver calling `/download` receive `403` | **PASS** |
| 8 | Invalid upload is rejected | `.exe` file, spoofed `%PDF` magic bytes, and `../../` path traversal filenames all return `400 Bad Request` | **PASS** |
| 9 | Duplicate / concurrent approval cannot succeed twice | 5 concurrent `POST /approve` threads (pessimistic write lock `SELECT ... FOR UPDATE`): `1` × `200 OK`, `4` × `409 Conflict`; sequential retry also `409 Conflict` | **PASS** |

---

## 6. Per-Class Backend Test Breakdown (`mvn clean package`)

| Test Class | Type | Tests Run | Passed | Skipped | Time |
|---|---|---:|---:|---:|---|
| `ApprovalUnitTest` | Unit (Mockito + `@TempDir`) | 10 | 10 | 0 | 1.348 s |
| `AdminDashboardAndApproverManagementTest` | Integration | 3 | 3 | 0 | 18.28 s |
| `AdminWorkflowConfigIntegrationTest` | Integration | 5 | 5 | 0 | 3.082 s |
| `ApprovalEngineIntegrationTest` | Integration | 9 | 9 | 0 | 20.99 s |
| `ApproverDashboardIntegrationTest` | Integration | 1 | 1 | 0 | 2.758 s |
| `AuthIntegrationTest` | Integration | 5 | 5 | 0 | 1.306 s |
| `AuthorizationRulesIntegrationTest` | Integration | 5 | 5 | 0 | 4.495 s |
| `BackendFoundationsIntegrationTest` | Integration | 8 | 8 | 0 | 2.282 s |
| `EndToEndApplicationTest` | Full E2E Integration | 3 | 3 | 0 | 5.164 s |
| `HistoryAndNotificationIsolationTest` | Integration | 2 | 2 | 0 | 3.917 s |
| `LocalConfigIntegrationTest` | Config / Env | 3 | 3 | 0 | 0.120 s |
| `SchemaAndPersistenceIntegrationTest` | Integration | 4 | 4 | 0 | 3.524 s |
| `SubmitterDocumentSubmissionIntegrationTest` | Integration | 4 | 4 | 0 | 5.987 s |
| `PostgresEnvConnectionTest` | Real PostgreSQL 18.3 E2E (run separately with `VERIFY_REAL_POSTGRES=true`) | 2 | 2 | 0 | 13.31 s |
| **Total Verified Across H2 + PostgreSQL 18.3** | **Unit + Integration + PG E2E** | **64** | **64** | **0** | — |

---

## 7. Remaining Limitations (MVP Scope)

1. **In-memory token revocation**: `TokenBlacklistService` uses a process-local `ConcurrentHashMap`. Multi-instance horizontal scaling would require a shared store (e.g., Redis) for cross-node logout revocation.
2. **Local filesystem attachment storage**: Uploaded PDF/DOCX files are written under the local disk directory configured via `app.storage.upload-dir`. Multi-node production deployments should back `FileStorageService` with object storage (S3/GCS).
3. **`HttpOnly` cookie TLS flag**: Auth cookies emit with `HttpOnly` + `SameSite=Lax` without `Secure=true` for local `http://localhost` development; HTTPS production deployments should enable `Secure=true`.
4. **No live headless browser E2E runner**: Frontend flows are verified via Vitest + React Testing Library (`13/13` tests across `App.test.jsx` and `axiosClient.test.js`) plus full Vite production bundling, while HTTP APIs, Spring Security, JPA transactions, and database persistence are verified via Spring `MockMvc` against both H2 and PostgreSQL 18.3. Adding Playwright against a running Spring Boot + PostgreSQL stack would add live browser DOM-to-SQL coverage if needed.
