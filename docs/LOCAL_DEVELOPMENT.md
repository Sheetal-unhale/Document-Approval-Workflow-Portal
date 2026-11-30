# Local Development Setup Guide

This guide covers prerequisites, PostgreSQL database creation, environment variable configuration, and running the backend and frontend locally without committing or hardcoding any secrets.

---

## 1. Prerequisites

Ensure the following tools are installed on your development machine:

| Tool | Required Version | Detected on Machine | Notes |
| :--- | :--- | :--- | :--- |
| **Java JDK** | Java 17 or 21+ | JDK 25 (`C:\Program Files\Java\jdk-25`) | Maven compiler targets Java 21 (`<release>21</release>`). Set `JAVA_HOME` to your JDK path. |
| **Apache Maven** | 3.9+ | Maven 3.9.16 (`C:\ProgramData\chocolatey\lib\maven\apache-maven-3.9.16\bin\mvn.cmd`) | Used to build and test `backend/`. |
| **PostgreSQL** | 14+ | PostgreSQL 18.3 (`C:\Program Files\PostgreSQL\18\bin`) | Add `C:\Program Files\PostgreSQL\18\bin` to `PATH` or invoke binaries directly. |
| **Node.js & npm** | Node 18+ / 20+ | Node v24.15.0 (`C:\Program Files\nodejs`) | Used to run and test `frontend/`. |

---

## 2. PostgreSQL Database Creation Instructions

### Option A: Using Local PostgreSQL Service (Default Port `5432`)
1. Ensure the PostgreSQL Windows service is running, or start a local PostgreSQL cluster using `pg_ctl`:
   ```powershell
   # If initializing a user-owned local data directory (no Administrator privilege required):
   & "C:\Program Files\PostgreSQL\18\bin\initdb.exe" -D c:\project\.pgdata -U postgres -E UTF8 --auth=trust
   & "C:\Program Files\PostgreSQL\18\bin\pg_ctl.exe" -D c:\project\.pgdata -l c:\project\.pgdata\postgres.log start
   ```
2. Create the application database and dedicated database user (replace `<DB_USERNAME>` and `<DB_PASSWORD>` with your local values):
   ```powershell
   & "C:\Program Files\PostgreSQL\18\bin\psql.exe" -h localhost -p 5432 -U postgres -c "CREATE ROLE approval_user WITH LOGIN PASSWORD 'your_local_db_password';"
   & "C:\Program Files\PostgreSQL\18\bin\psql.exe" -h localhost -p 5432 -U postgres -c "CREATE DATABASE approval_portal OWNER approval_user;"
   ```
3. Verify connectivity:
   ```powershell
   & "C:\Program Files\PostgreSQL\18\bin\pg_isready.exe" -h localhost -p 5432 -d approval_portal -U approval_user
   ```

---

## 3. Backend Local Configuration & Run Instructions

### Required Environment Variables
The backend (`backend/src/main/resources/application.yml`) reads database credentials, ports, CORS allowed origin, and JWT secrets strictly from environment variables (see `backend/.env.example`):

| Variable | Description | Example Local Value |
| :--- | :--- | :--- |
| `DB_HOST` | PostgreSQL hostname | `localhost` |
| `DB_PORT` | PostgreSQL port | `5432` |
| `DB_NAME` | PostgreSQL database name | `approval_portal` |
| `DB_USERNAME` | PostgreSQL username (no hardcoded fallback) | `approval_user` |
| `DB_PASSWORD` | PostgreSQL password (no hardcoded fallback) | *(your local DB password)* |
| `SERVER_PORT` | Spring Boot HTTP port | `8080` |
| `FRONTEND_ORIGIN` | Single allowed CORS origin for the frontend | `http://localhost:5173` |
| `JWT_SECRET` | HMAC-SHA256 signing key (>= 32 characters, no hardcoded fallback) | *(32+ char random string)* |
| `JWT_EXPIRATION_MS` | JWT token validity in milliseconds | `86400000` |
| `ADMIN_EMAIL` | Seeded Admin email (optional startup seed) | `admin@approval.local` |
| `ADMIN_PASSWORD` | Seeded Admin password (optional startup seed) | *(your local admin password)* |

### Running the Backend Locally (PowerShell)
```powershell
cd c:\project\backend

$env:JAVA_HOME = "C:\Program Files\Java\jdk-25"
$env:DB_HOST = "localhost"
$env:DB_PORT = "5432"
$env:DB_NAME = "approval_portal"
$env:DB_USERNAME = "approval_user"
$env:DB_PASSWORD = "<your_local_db_password>"
$env:SERVER_PORT = "8080"
$env:FRONTEND_ORIGIN = "http://localhost:5173"
$env:JWT_SECRET = "<generate_at_least_32_char_secret_key>"

& "C:\ProgramData\chocolatey\lib\maven\apache-maven-3.9.16\bin\mvn.cmd" spring-boot:run
```

### Flyway Baseline & Automatic Migrations
- Flyway is enabled at startup (`spring.flyway.enabled=true`, `spring.flyway.baseline-on-migrate=true`, `spring.flyway.baseline-version=0`).
- Migrations are stored in `backend/src/main/resources/db/migration/V1__baseline_schema.sql` and create:
  - `users`
  - `workflow_configs`
  - `documents`
  - `approval_tasks`
- Hibernate is set to `spring.jpa.hibernate.ddl-auto=validate` so schema changes are strictly governed by Flyway.

### Health Endpoint (Spring Boot Actuator)
Once the backend is running, verify application and PostgreSQL health at:
```powershell
Invoke-RestMethod http://localhost:8080/actuator/health
```
Expected response:
```json
{
  "status": "UP",
  "components": {
    "db": {
      "status": "UP",
      "details": {
        "database": "PostgreSQL"
      }
    },
    "diskSpace": { "status": "UP" },
    "ping": { "status": "UP" }
  }
}
```

---

## 4. Frontend Local Configuration & Run Instructions

### Environment Variables
Copy `frontend/.env.example` to `frontend/.env` (ignored by Git):

| Variable | Description | Default / Example |
| :--- | :--- | :--- |
| `VITE_PORT` | Vite development server port | `5173` |
| `VITE_API_BASE_URL` | Backend REST API base URL | `http://localhost:8080/api` |

### Installing Dependencies & Starting the React Development Server
```powershell
cd c:\project\frontend
npm install
npm run dev
```
The Vite dev server starts at `http://localhost:5173` (matching `FRONTEND_ORIGIN` on the backend CORS configuration).
