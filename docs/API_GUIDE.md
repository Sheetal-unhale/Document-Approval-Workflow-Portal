# REST API Guide — Document Approval Workflow Portal

- **Base URLs:** Every API route is mapped under both `/api/...` (default used by the React frontend) and `/api/v1/...`.
- **Interactive OpenAPI / Swagger UI (when backend is running):**
  - Swagger UI: `http://localhost:8080/swagger-ui/index.html`
  - OpenAPI JSON: `http://localhost:8080/v3/api-docs`
- **Authentication:** Send `Authorization: Bearer <accessToken>` header or the `HttpOnly` cookie (`approval_token`) set by `/api/auth/login` and `/api/auth/register`.

---

## 1. Standard Error Format (`ApiErrorResponse`)

All `4xx` / `5xx` errors return structured JSON from `GlobalExceptionHandler`:

```json
{
  "timestamp": "2026-11-30T09:15:00Z",
  "status": 400,
  "error": "BAD_REQUEST",
  "message": "Validation failed for one or more fields",
  "path": "/api/auth/register",
  "fieldErrors": {
    "password": "Password must contain at least one uppercase letter, one lowercase letter, and one digit"
  }
}
```

| HTTP Status | Meaning |
|---|---|
| `400 Bad Request` | Bean validation failure, invalid upload extension/signature, missing rejection comment, duplicate/self-same workflow approver, inactive document type |
| `401 Unauthorized` | Missing/invalid/revoked/expired JWT, bad credentials, or deactivated user (`is_active=false`) |
| `403 Forbidden` | Valid user lacks required role or resource permission (e.g., wrong submitter, wrong approver, pre-activation Level 2 view, Admin attempt to approve) |
| `404 Not Found` | Entity or file resource does not exist |
| `409 Conflict` | Workflow already finalized, Level 2 skip attempt, duplicate/concurrent approval race, or duplicate email/code |

---

## 2. Authentication & Password Rotation (`/api/auth`)

| Method | Path | Access | Request Body / Params | Response / Notes |
|---|---|---|---|---|
| `POST` | `/api/auth/register`, `/api/auth/signup` | Public | `{ "fullName", "email", "password" }` | `201 Created` — Always assigns `SUBMITTER` role (extra role fields rejected/ignored); returns `AuthResponse` + sets `HttpOnly` cookie |
| `POST` | `/api/auth/login` | Public | `{ "email", "password" }` | `200 OK` — Returns `AuthResponse` (`accessToken`, `tokenType`, `expiresInMs`, `user`) + sets cookie |
| `GET` | `/api/auth/me` | Authenticated | — | `200 OK` — Current `UserSummaryResponse` (incl. `mustChangePassword`, `roles`) |
| `POST` | `/api/auth/logout` | Authenticated | — | `200 OK` — Revokes token in `TokenBlacklistService` and clears auth cookie |
| `POST` | `/api/auth/change-password` | Authenticated | `{ "currentPassword", "newPassword" }` | `200 OK` — Updates BCrypt password hash and clears `mustChangePassword=false` |

---

## 3. Document Types Catalogue (`/api/document-types`)

| Method | Path | Access | Request / Params | Response |
|---|---|---|---|---|
| `GET` | `/api/document-types` | Authenticated | `?page=0&size=20` | `200 OK` — Paginated list of all `DocumentTypeResponse` |
| `GET` | `/api/document-types/active` | Authenticated | — | `200 OK` — Array of active document types for Submitter submission dropdown |
| `GET` | `/api/document-types/{code}` | Authenticated | Path `code` (e.g. `INVOICE`) | `200 OK` — Single `DocumentTypeResponse` |
| `POST` | `/api/document-types` | `ADMIN` | `{ "code", "name", "description", "active" }` | `201 Created` |

---

## 4. Admin Management (`/api/admin`)

All endpoints under `/api/admin/**` enforce `@PreAuthorize("hasRole('ADMIN')")` (`403 Forbidden` for non-Admins).

| Method | Path | Payload / Params | Description |
|---|---|---|---|
| `GET` | `/api/admin/dashboard` | — | KPIs (`totalSubmitters`, `activeApprovers`, `totalDocuments`, `pendingDocuments`, `approvedDocuments`, `rejectedDocuments`, `recentSubmissions`) |
| `GET` | `/api/admin/approvers` | — | Lists all `APPROVER` users with `assignedWorkflowRoles` (never returns password hashes or initial passwords) |
| `POST` | `/api/admin/approvers` | `{ "fullName", "email", "password", "mustChangePassword" }` | `201 Created` — Creates unique `APPROVER` account (`mustChangePassword` defaults to `true`) |
| `PUT` | `/api/admin/approvers/{approverId}` | `{ "fullName", "email" }` | Updates approver profile details |
| `PATCH` | `/api/admin/approvers/{approverId}/status` | `{ "active": true\|false }` | Activates/deactivates approver |
| `POST` | `/api/admin/approvers/{approverId}/reset-password` | `{ "newTemporaryPassword" }` | Resets approver password and sets `mustChangePassword=true` |
| `GET` | `/api/admin/users` | `?page=0&size=20` | Paginated list of all user accounts |
| `PATCH` | `/api/admin/users/{userId}/status` | `{ "active": true\|false }` | Activates/deactivates any user; deactivated users receive `401` on all subsequent requests |
| `GET` | `/api/admin/document-types` | — | Lists all document types for Admin management |
| `POST` | `/api/admin/document-types` | `{ "code", "name", "description", "active" }` | `201 Created` — Creates a new document type |
| `PUT` | `/api/admin/document-types/{id}` | `{ "code", "name", "description", "active" }` | Updates name, description, or active toggle |
| `GET` | `/api/admin/document-types/{id}/workflow` | — | Returns current configured Level 1 & Level 2 `WorkflowConfigResponse` |
| `PUT` | `/api/admin/document-types/{id}/workflow` | `{ "approver1Id", "approver2Id" }` (aliases `level1ApproverId`, `level2ApproverId`) | Validates two **distinct, active `APPROVER`** users and saves Level 1 & Level 2 workflow steps |
| `GET` | `/api/admin/workflow-configs` | — | Lists workflow configurations across all document types |
| `PUT` | `/api/admin/workflow-configs/{docTypeCode}` | `{ "approver1Id", "approver2Id" }` | Configures two-level workflow by document type code |
| `GET` | `/api/admin/documents` | `?page=0&size=20` | Lists all submitted documents across the organization |
| `GET` | `/api/admin/documents/{documentId}` | — | Returns complete document details, steps, and audit history for any document |

---

## 5. Document Submission, Tracking & Download (`/api/documents`)

| Method | Path | Access | Payload / Params | Description |
|---|---|---|---|---|
| `POST` | `/api/documents` | `SUBMITTER` | `multipart/form-data`: `title`, `documentTypeCode`, optional `description`, `file` (`.pdf` or `.docx`) | `201 Created` — Validates active type & 2 distinct active approvers, stores UUID file safely, snapshots L1 (`PENDING`) & L2 (`WAITING`), writes `SUBMITTED` history & `TASK_ASSIGNED` notification |
| `POST` | `/api/documents` (`application/json`) | `SUBMITTER` | `{ "title", "documentTypeCode", "description", "originalFilename", "mimeType", "fileSize" }` | `201 Created` — Metadata submission helper |
| `GET` | `/api/documents/my`, `/api/documents` | `SUBMITTER` | `?page=0&size=20` | Authenticated submitter's own documents only |
| `GET` | `/api/documents/my/dashboard`, `/api/documents/dashboard` | `SUBMITTER` | — | `totalSubmitted`, `pendingCount` (incl. `IN_REVIEW`), `approvedCount`, `rejectedCount`, `recentDocuments` |
| `GET` | `/api/documents/{documentId}` | `OWNER` \| `ADMIN` \| Authorized `APPROVER` | — | Returns full `DocumentResponse` (`approvalRequests` + `history`); `403 Forbidden` if unauthorized or Level 2 still `WAITING`/`CANCELLED` |
| `GET` | `/api/documents/{documentId}/history` | `OWNER` \| `ADMIN` \| Authorized `APPROVER` | — | Chronological list of `ApprovalHistoryResponse` events |
| `GET` | `/api/documents/{documentId}/download` | `OWNER` \| `ADMIN` \| Authorized `APPROVER` | — | Streams original attachment with `Content-Disposition: attachment` |

---

## 6. Approver Dashboard, Task Review & Decision Engine (`/api/approvals`)

Aliases also exist at `/api/tasks/**` and `/api/approval-requests/**`. All queries filter strictly by the authenticated approver ID from `SecurityContext`.

| Method | Path | Access | Payload / Params | Description |
|---|---|---|---|---|
| `GET` | `/api/approvals/dashboard` | Assigned `APPROVER` | — | `pendingCount`, `approvedCount`, `rejectedCount` scoped to caller |
| `GET` | `/api/approvals/pending` | Assigned `APPROVER` | `?page=0&size=20` | Actionable `PENDING` tasks owned by caller (`Level 1` on submit; `Level 2` only after L1 approves) |
| `GET` | `/api/approvals/history` | Assigned `APPROVER` | `?page=0&size=20` | Completed `APPROVED` / `REJECTED` tasks acted upon by caller |
| `GET` | `/api/approvals/{id}` | Assigned `APPROVER` | — | Detailed task + document metadata, workflow steps, and prior comments (`403` if unassigned or still `WAITING`/`CANCELLED`) |
| `POST` | `/api/approvals/{id}/approve` | Assigned `APPROVER` | Optional `{ "comments": "..." }` | `200 OK` — Locks task & document (`SELECT ... FOR UPDATE`), validates L1 before L2, promotes L2 to `PENDING` + `IN_REVIEW` (if L1) or sets `APPROVED` (if L2), writes history + notifications. Returns `409 Conflict` on duplicate/race or skip attempt |
| `POST` | `/api/approvals/{id}/reject` | Assigned `APPROVER` | Required non-empty `{ "comments": "..." }` | `200 OK` — Marks task `REJECTED`, cancels later `WAITING` tasks (`CANCELLED`), sets document `REJECTED`, saves comment, writes history + `DOCUMENT_REJECTED` notification. Returns `400` if comment is blank |

---

## 7. In-App Notifications (`/api/notifications`)

| Method | Path | Access | Description |
|---|---|---|---|
| `GET` | `/api/notifications` | Authenticated | Returns caller's `unreadCount` and latest `notifications` strictly scoped to `recipient_user_id` |
| `PATCH` | `/api/notifications/{notificationId}/read` | Notification Owner | Marks single notification as read (`403` if owned by another user) |
| `POST` | `/api/notifications/read-all` | Authenticated | Marks all unread notifications belonging to caller as read |

---

## 8. Operations & Health (`/actuator`)

| Method | Path | Access | Description |
|---|---|---|---|
| `GET` | `/actuator/health` | Public | Application + PostgreSQL DB health probe |
| `GET` | `/actuator/info` | Public | Application info endpoint |
