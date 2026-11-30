# Live Demo Script — Document Approval Workflow Portal

Use this step-by-step script for a clean local demonstration. Replace `<...>` placeholders with the local-development passwords configured in your environment variables before starting.

---

## Pre-Demo Local Startup Checklist

1. **PostgreSQL**: Start local PostgreSQL and create a clean database (`approval_portal`).
2. **Backend (`:8080`)**:
   - Export `DB_HOST`, `DB_PORT`, `DB_NAME`, `DB_USERNAME`, `DB_PASSWORD`, `JWT_SECRET`, `FRONTEND_ORIGIN=http://localhost:5173`.
   - Export optional bootstrap credentials:
     - `ADMIN_EMAIL=admin@approval.local`, `ADMIN_PASSWORD=<YOUR_LOCAL_ADMIN_PASSWORD>`
     - `DEMO_APPROVERS_INITIAL_PASSWORD=<YOUR_LOCAL_DEMO_APPROVER_PASSWORD>`
   - Start backend: `cd backend && mvn spring-boot:run`
   - Verify `http://localhost:8080/actuator/health` returns `"status": "UP"` and open `http://localhost:8080/swagger-ui/index.html` in a tab for API showcase.
3. **Frontend (`:5173`)**:
   - Copy `frontend/.env.example` to `frontend/.env`.
   - Start frontend: `cd frontend && npm install && npm run dev`
   - Prepare a sample `.pdf` file and a sample `.docx` file on your local machine (plus an invalid `.txt`/`.exe` file if demonstrating upload validation).

---

## Act 1 — Admin Setup, Approvers & Two-Level Workflows

1. Open `http://localhost:5173/login` and log in as **Admin** (`admin@approval.local` / `<YOUR_LOCAL_ADMIN_PASSWORD>`).
2. **Admin Dashboard (`/admin`)**:
   - Show KPI cards (`Total Submitters`, `Active Approvers`, `Total Documents`, `Pending`, `Approved`, `Rejected`).
   - Scroll to **Approver Management**: point out the four unique demo approvers (`invoice.reviewer@approval.com`, `invoice.manager@approval.com`, `purchase.reviewer@approval.com`, `purchase.manager@approval.com`) and note that initial passwords are never returned by any API and `Must Change Password` is enabled.
3. **Document Types & Approval Workflows**:
   - Inspect `INVOICE` -> `Invoice Reviewer (Step 1)` -> `Invoice Manager (Step 2)`.
   - Inspect `PURCHASE_REQUEST` -> `Purchase Reviewer (Step 1)` -> `Purchase Manager (Step 2)`.
   - Briefly attempt selecting the same approver for Level 1 and Level 2 to show client + server duplicate-approver validation.

---

## Act 2 — Submitter Registration & Invoice Submission

1. Log out of Admin and click **Sign Up** (`/signup`).
2. Register a new submitter (e.g., `demo.submitter@approval.local`). Point out that public signup automatically assigns `SUBMITTER` only and redirects to `/submitter`.
3. Click **Submit Document**:
   - Title: `Q4 Cloud Infrastructure Invoice`
   - Document Type: `Invoice (INVOICE)`
   - Upload your valid `.pdf` file and click **Submit Document** (point out the upload progress indicator).
4. Observe the document appears in **Recent Documents** with status **`PENDING`**, Level 1 **`PENDING`**, Level 2 **`WAITING`**, and `SUBMITTED` in its tracking timeline.

---

## Act 3 — First-Login Password Rotation & Invoice Level 1 Approval

1. Log in as **`invoice.reviewer@approval.com`** with `<YOUR_LOCAL_DEMO_APPROVER_PASSWORD>`.
2. Show automatic forced redirect to **`/change-password`** (`must_change_password = true`); attempt navigating to `/approver` manually to confirm route protection blocks access until password rotation completes.
3. Enter a new password and submit -> automatically enters **Approver Dashboard (`/approver`)**.
4. Show `1` pending task (`Q4 Cloud Infrastructure Invoice`, Step `Level 1`); click **Review Document**.
5. On **Document Review (`/approver/tasks/:id`)**:
   - Download the PDF attachment (`Download Attachment`).
   - Add comment: `"Line items and vendor totals verified."`
   - Click **Approve** -> confirm in the **"Confirm Approval?"** modal.
6. Verify pending queue is now `0` and the document moves into **Completed Review History**.

---

## Act 4 — Queue Isolation & Invoice Level 2 Approval

1. Log in quickly as **`purchase.reviewer@approval.com`**, change initial password, and confirm **0 pending tasks** (proves `INVOICE` never leaks into `PURCHASE_REQUEST` approver queues).
2. Log in as **`invoice.manager@approval.com`**, change initial password, open the newly activated **Level 2** Invoice task, point out Level 1's comment is visible, and click **Approve** -> confirm modal -> document becomes **`APPROVED`**.
3. Log back in as **Submitter** (`demo.submitter@approval.local`):
   - Click the **Notifications Bell** to show the `DOCUMENT_APPROVED` notification and mark it read.
   - Open document details to view the full **3-event timeline** (`SUBMITTED` -> L1 `APPROVED` -> L2 `APPROVED` -> Final `APPROVED`).

---

## Act 5 — Purchase Request Flow & Rejection Handling

1. Still as **Submitter**, submit a **`PURCHASE_REQUEST`** with your `.docx` file (`"New Engineering Laptops"`).
2. Approve Level 1 as `purchase.reviewer@approval.com` (`IN_REVIEW`).
3. Log in as **`purchase.manager@approval.com`**, change initial password, and click **Reject** on the Level 2 task without a comment (show mandatory comment validation), then enter `"Deferred to Q1 budget cycle"` and confirm in **"Confirm Rejection?"**.
4. Show Submitter receives `DOCUMENT_REJECTED` notification and status shows **`REJECTED`**. (Optionally demonstrate a Level 1 rejection cancelling Level 2 as `CANCELLED`.)

---

## Act 6 — Security & Admin Visibility Wrap-Up

1. Log back in as **Admin** (`/admin`) to display updated KPI counts (`Approved: 1`, `Rejected: 1`) and open complete document history from **Recent Submissions**.
2. Mention enforced automated security tests in [EndToEndApplicationTest.java](../backend/src/test/java/com/approval/EndToEndApplicationTest.java): invalid upload rejection (`400`), cross-user download blocking (`403`), Level 2 skip prevention (`409`), Admin non-approval (`403`), and concurrent approval locking (`1×200`, duplicates `409`).
