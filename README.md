# MediCore HMS

A cloud hospital management system for independent hospitals of 20–100 beds in India.
This repository holds the **MVP**: one complete OPD visit, from patient registration to a printed receipt,
on synthetic data.

| Part | Technology |
| --- | --- |
| `backend/` | Java 21, Spring Boot 3.4 (modular monolith), PostgreSQL, Flyway, REST + OpenAPI |
| `frontend/` | Next.js 15, React 19, TypeScript, Tailwind CSS |
| `docker-compose.yml` | Local PostgreSQL 16 |

## What the MVP does

The OPD visit end to end, plus the hospital side (wards, lab, pharmacy), for seven roles:

| Role | Can do |
| --- | --- |
| Receptionist | Search or register patients (auto UHID, duplicate warning), book appointments, add walk-ins with tokens, check in, reschedule, cancel |
| Doctor | Work through their own queue, record vitals, symptoms, notes, diagnosis, plan, lab orders and follow-up, prescribe from a medicine catalogue, finalize, print the prescription, correct a finalized record with a reason (history kept) |
| Cashier | Bill a visit (consultation fee filled in), add services, give a discount (over 10% goes to the admin), take cash, UPI or card payments, print numbered receipts |
| Hospital admin | Owner dashboard with trends, approve or reject discounts, manage doctors and fees, services, departments, staff accounts and passwords, read the audit log |
| Nurse | Bed board, ward round list, vitals and nursing notes, bed transfers, mark beds clean |
| Lab technician | Worklist of tests from OPD and the wards, sample collection, result entry with automatic high/low flags, printed reports |
| Pharmacist | Today's prescriptions, dispensing with quantities worked out and earliest-expiry batches first, pharmacy bills, stock receipt, low-stock and expiry alerts |

Inpatients (IPD): colour-coded bed board, admission with deposit, daily doctor rounds (visit fee added
automatically), transfers, a running bill (bed days by ward rate, services, lab, pharmacy, deposits),
discharge with a printed discharge summary and final bill. Also a waiting-room TV screen and a patient
timeline.

Built in: tenant isolation between hospitals, role checks on every request, an audit log of every
sensitive action (including opening a patient record), safe concurrent numbering (UHID, tokens,
bills, receipts), and payments that are never recorded twice if a request is retried.

Online booking: patients book an OPD slot on their phone at `/book/PHC` (no sign-in, English or
Marathi), get a booking number, and can look it up or cancel it with that number and their mobile
number. Requests appear on Appointments & queue; reception checks the person in against their record
(matched by mobile number) or registers them first, and the visit joins the queue with a token.
Nothing typed on the public page creates a patient record by itself. Slots come from each doctor's
OPD days and timings (15 minutes, two patients per slot, up to 7 days ahead); casualty and visiting
doctors show "walk in" or "call to book" instead. Online booking (in the menu) has the link, a message
to share and a printable QR poster for reception.

Prescriptions and receipts print from the browser ("Print or save as PDF").

Not in the MVP (later phases): OT, ICU charting, insurance/TPA, purchase orders and suppliers,
mobile apps, payment gateway, SMS/WhatsApp messages (so no OTP on online booking yet), ABDM and FHIR.

## Run everything with Docker (one command)

Only [Docker Desktop](https://www.docker.com/products/docker-desktop/) is needed. From the project folder:

```
docker compose up -d --build
```

or double-click `scripts\start-all.cmd`. This starts the database, the backend and the web app
together. The first start builds everything and takes a few minutes; after that it takes seconds.
Open http://localhost:3000 and sign in with a demo account below.

- Stop: `docker compose down` (or `scripts\stop-all.cmd`). The data stays.
- Start with a fresh database: `docker compose down -v`, then start again.
- After changing the code: run the start command again; `--build` rebuilds what changed.
- The database is still on port 5433 for DBeaver.

The web app uses port 3000, so stop the development servers below before starting Docker
(`scripts\start-all.cmd` stops them for you). Both ways use the same database, so your data carries over.

## Put it online

`deploy/` has everything to run MediCore on a server with HTTPS and nightly backups, set up with one
command. Follow [deploy/README.md](deploy/README.md). A hosted server makes its own demo password; the
one below works only on your own computer.

## Run it for development (Windows)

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

This starts PostgreSQL on port 5433 (not the usual 5432, so it can run beside other projects' databases) with a `medicore` database (for the app) and a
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

The main demo hospital is the client, **Patil Hospital Multispeciality & Critical Care (ICU) Centre,
Chopda**. Its name, address, phone, departments, doctors and services come from its public website
(patilhospital.org). Staff names, patients and every clinical record are synthetic. Doctors'
registration numbers are left blank for the hospital to fill in.

| Email | Role | Hospital |
| --- | --- | --- |
| admin@patilhospital.demo | Admin | Patil Hospital, Chopda |
| reception@patilhospital.demo | Receptionist | Patil Hospital |
| doctor@patilhospital.demo | Dr. Sharad Patil, General Medicine | Patil Hospital |
| dr.pratibha@patilhospital.demo | Dr. Pratibha Patil, Obstetrics & Gynaecology | Patil Hospital |
| dr.bharat@patilhospital.demo | Dr. Bharat Patil, Orthopaedics | Patil Hospital |
| dr.prafulla@patilhospital.demo | Dr. Prafulla Patil, Paediatrics | Patil Hospital |
| dr.chandrakant@ / dr.sharvari@patilhospital.demo | Casualty & Emergency | Patil Hospital |
| dr.somani@ / dr.rajule@patilhospital.demo | Visiting: General Surgery, Orthopaedics | Patil Hospital |
| cashier@patilhospital.demo | Cashier | Patil Hospital |
| nurse@patilhospital.demo | Nurse | Patil Hospital |
| lab@patilhospital.demo | Lab technician | Patil Hospital |
| pharmacy@patilhospital.demo | Pharmacist | Patil Hospital |
| admin@hospital-b.demo | Admin | Demo Hospital B, Nashik (fictional, to show data separation) |
| doctor@hospital-b.demo | Doctor | Demo Hospital B |

Patil Hospital also has three months of synthetic OPD history, its 62 beds (general, maternity,
semi-special, special and deluxe AC rooms, ICU and paediatric ICU) with about 38 patients admitted,
16 lab tests with past reports, and about 100 medicines in stock (a few low or close to expiry).

### Demo script (about 15 minutes)

0. **Online booking**: on a phone (or a narrow browser window) open `http://localhost:3000/book/PHC`, switch
   to मराठी, pick Dr. Sharad Patil, a time and enter a patient. Note the booking number. Then as reception,
   Appointments & queue shows it under Online bookings; pick tomorrow's date to see it, or use one of
   today's demo requests: "Check in as …" puts the person in the queue with a token.
1. **Reception** (`reception@patilhospital.demo`): Patients → Register new patient. Then register the same
   person again to show the duplicate warning. Open the patient → Book appointment or walk-in → choose
   Dr. Sharad Patil → walk-in. A token is issued.
2. **Doctor** (`doctor@patilhospital.demo`, in a second browser or a private window): My worklist → Start
   consultation. Enter vitals, symptoms, diagnosis; add medicines; Finalize; Print prescription.
   Then "Correct this record" with a reason to show the correction history.
3. **Cashier** (`cashier@patilhospital.demo`): Billing → Create bill. Add a service, give a 20% discount
   (goes to the admin), then after approval record a UPI payment and print the receipt.
4. **Admin** (`admin@patilhospital.demo`): approve the discount from the Dashboard or Billing, then show
   today's summary and the audit log.
5. **Lab** (`lab@patilhospital.demo`): the CBC from step 2 is on the worklist. Sample collected → Enter
   results (a low haemoglobin is flagged as you type) → Complete and release; the report prints.
6. **Pharmacy** (`pharmacy@patilhospital.demo`): the prescription from step 2 is waiting. Dispense → the
   quantities are worked out from the dose and days → collect by UPI → pharmacy bill prints.
7. **Wards**: Beds & inpatients shows the bed board. Admit a patient to a free bed with a deposit; as the
   nurse record vitals; as the doctor add a round (the visit fee lands on the bill) and later discharge;
   print the discharge summary and the final bill.
8. **Safety**: as the receptionist, try to open the consultation link: refused. Sign in as
   `admin@hospital-b.demo`: none of Hospital A's patients are visible.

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
| `DB_URL` | `jdbc:postgresql://localhost:5433/medicore` | |
| `DB_USERNAME` / `DB_PASSWORD` | `medicore` / `medicore` | |
| `JWT_SECRET` | a local-only value | **Must be set** (32+ characters) anywhere except your own computer |
| `COOKIE_SECURE` | `false` | Set `true` when served over HTTPS |
| `BACKEND_URL` (frontend) | `http://localhost:8080` | Where the web app forwards `/api` calls |
| `NEXT_PUBLIC_SHOW_DEMO_ACCOUNTS` (frontend) | shown | Set `false` to hide the demo account list on the sign-in page |

## Project structure

```
backend/src/main/java/com/medicore/hms/
  identity/    sign-in, roles, session tokens, security rules, staff accounts
  tenant/      hospitals (tenants)
  facility/    departments, doctors, billable services
  patient/     registration, UHID, search, duplicate check
  scheduling/  appointments, walk-ins, tokens, queue
  clinical/    consultations, prescriptions, corrections, medicine catalogue
  billing/     invoices, discounts, payments, receipts
  reporting/   today's summary
  audit/       append-only audit log
  common/      errors, IST dates, counters and locks
  demo/        demo data loader (profile "demo" only)
backend/src/main/resources/db/migration/   database changes (Flyway)
frontend/src/app/(app)/   screens: patients, appointments, worklist, consultations, billing,
                          settings, print pages, dashboard, audit, account
frontend/src/lib/         API client, types, formatting, navigation by role
```

## Rules every new feature follows

1. Every hospital-owned table has `hospital_id`, and every query filters by it.
2. The hospital always comes from the signed-in session, never from the request.
3. Another hospital's record answers **404 Not found**, the same as a record that does not exist.
4. Role checks happen on the server (`@PreAuthorize`). Hiding a button is not security.
5. Sensitive actions write an audit event in the same transaction.
6. Database changes go in a new Flyway file (`V2__...sql`); never edit an applied one.
7. Synthetic data only until a healthcare compliance review is done.
