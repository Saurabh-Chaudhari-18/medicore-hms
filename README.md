# MediCore HMS

A cloud hospital management system for independent hospitals of 20–100 beds in India.
This repository holds the **MVP**: one complete OPD visit, from patient registration to a printed receipt,
on synthetic data.

| Part | Technology |
| --- | --- |
| `backend/` | Java 21, Spring Boot 3.4 (modular monolith), PostgreSQL, Flyway, REST + OpenAPI |
| `frontend/` | Next.js 15, React 19, TypeScript, Tailwind CSS |
| `docker-compose.yml` | Local PostgreSQL 16 |

## What works today (step 1: foundation)

- Sign-in with a secure session cookie (HttpOnly, SameSite=Strict, 8-hour expiry)
- Four roles: hospital admin, receptionist, doctor, cashier
- Two demo hospitals as separate tenants: neither can see the other's data
- Departments: every role can view; only admins can add
- Audit log of sign-ins and changes, visible to admins
- Automated tests for sign-in, role checks and tenant isolation

Next steps, in order: patient registration (UHID) → appointments and queue → consultation →
prescription → OPD billing → today's summary.

## Run it on your computer (Windows)

### 1. Install once

- [Git](https://git-scm.com/download/win)
- [Java 21 JDK](https://adoptium.net/temurin/releases/?version=21) (Temurin)
- [Maven 3.9](https://maven.apache.org/download.cgi): unzip it and add its `bin` folder to your PATH.
  IntelliJ IDEA also includes Maven if you prefer to use that.
- [Node.js 22 LTS](https://nodejs.org/)
- [Docker Desktop](https://www.docker.com/products/docker-desktop/)

Check: `java -version`, `mvn -v`, `node -v` and `docker -v` should all print versions.

### 2. Start the database

```bash
docker compose up -d
```

This starts PostgreSQL on port 5432 with a `medicore` database (for the app) and a
`medicore_test` database (for the tests).

### 3. Start the backend (terminal 1)

```bash
cd backend
mvn spring-boot:run
```

The first run downloads dependencies, creates the tables and loads the demo data.
It is ready when you see `Started MediCoreApplication`. API docs: http://localhost:8080/swagger-ui.html

### 4. Start the web app (terminal 2)

```bash
cd frontend
npm install
npm run dev
```

Open http://localhost:3000.

### Demo accounts

All demo accounts use the password **`Demo@12345`** (synthetic data, demo use only).

| Email | Role | Hospital |
| --- | --- | --- |
| admin@hospital-a.demo | Admin | Demo Hospital A, Pune |
| reception@hospital-a.demo | Receptionist | Demo Hospital A |
| doctor@hospital-a.demo | Doctor | Demo Hospital A |
| cashier@hospital-a.demo | Cashier | Demo Hospital A |
| admin@hospital-b.demo | Admin | Demo Hospital B, Nashik |

Try it: sign in as the Hospital B admin and you will see only Hospital B's departments.
Sign in as the receptionist and the Add department form and the Audit log are not available.

## Run the tests

With the database running:

```bash
cd backend
mvn test
```

GitHub Actions runs the same tests, plus a frontend build, on every push (`.github/workflows/ci.yml`).

## Configuration

| Variable | Default | Notes |
| --- | --- | --- |
| `DB_URL` | `jdbc:postgresql://localhost:5432/medicore` | |
| `DB_USERNAME` / `DB_PASSWORD` | `medicore` / `medicore` | |
| `JWT_SECRET` | a local-only value | **Must be set** (32+ characters) anywhere except your own computer |
| `COOKIE_SECURE` | `false` | Set `true` when served over HTTPS |
| `BACKEND_URL` (frontend) | `http://localhost:8080` | Where the web app forwards `/api` calls |
| `NEXT_PUBLIC_SHOW_DEMO_ACCOUNTS` (frontend) | shown | Set `false` to hide the demo account list on the sign-in page |

## Project structure

```
backend/src/main/java/com/medicore/hms/
  identity/   sign-in, roles, session tokens, security rules
  tenant/     hospitals (tenants)
  facility/   departments (wards, rooms and beds come later)
  audit/      append-only audit log
  common/     error handling
  demo/       demo data loader (profile "demo" only)
backend/src/main/resources/db/migration/   database changes (Flyway)
frontend/src/app/      pages: login, dashboard, departments, audit log
frontend/src/lib/      API client, session, navigation by role
```

## Rules every new feature follows

1. Every hospital-owned table has `hospital_id`, and every query filters by it.
2. The hospital always comes from the signed-in session, never from the request.
3. Another hospital's record answers **404 Not found**, the same as a record that does not exist.
4. Role checks happen on the server (`@PreAuthorize`). Hiding a button is not security.
5. Sensitive actions write an audit event in the same transaction.
6. Database changes go in a new Flyway file (`V2__...sql`); never edit an applied one.
7. Synthetic data only until a healthcare compliance review is done.
