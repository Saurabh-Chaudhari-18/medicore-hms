# MediCore HMS

A cloud hospital management system for independent hospitals of 20–100 beds in India.
This repository holds the **MVP**: one complete OPD visit, from patient registration to a printed receipt,
on synthetic data.

| Part | Technology |
| --- | --- |
| `backend/` | Java 21, Spring Boot 3.4 (modular monolith), PostgreSQL, Flyway, REST + OpenAPI |
| `frontend/` | Next.js 15, React 19, TypeScript, Tailwind CSS |
| `docker-compose.yml` | Local PostgreSQL 16 |

## What it does

Since the MVP was approved, four more parts have been added (December 2026):

- **New look ("Ward board")**: theatre teal and turmeric, Mukta and Anek fonts that read Marathi and
  English alike, Marathi names under every menu item, a bed map on the owner's dashboard and a home
  page for each desk. The design direction is in `DESIGN.md`.
- **Money**: PM-JAY, MJPJAY, insurance and corporate claims from pre-authorisation to payment; what the
  payer covers and what the patient pays on the inpatient bill; GST on pharmacy counter bills; day-end
  cash closing for each person who takes money; CSV and Tally files for the accountant. Details below.
- **Clinical**: operation theatre (schedule, consent, the WHO surgical safety checklist, operation
  notes, the theatre charge on the bill), maternity (antenatal card with the due date worked out and
  danger signs, delivery and newborn record, birth register and birth report), the ICU hourly chart with
  fluid balance, and the nurses' medication chart with a medicine round.
- **Patients**: preferred language and WhatsApp consent on the record; WhatsApp buttons in the patient's
  language for appointments, prescriptions, reports ready, bills, discharge and follow-ups (staff press
  send; every message is logged); Marathi dose directions on the prescription and bilingual discharge
  and lab prints; a follow-ups and reminders desk; the owner's daily summary.

Then, at the end of December 2026, the registers the law requires and more clinical and ward work:

- **Radiology and PC&PNDT Form F**: X-ray and ultrasound orders from the consultation, reception or the
  ward, billed automatically; a worklist and signed reports with templates. Every ultrasound on a pregnant
  woman has a Form F: no scan before her declaration, no signed report before the doctor's declaration,
  and the monthly Form F report with its 5th-of-month deadline.
- **Registers and consents**: MLC register with police intimation letters; consent forms in English and
  Marathi (an operation cannot start without signed surgery and anaesthesia consents, except an audited
  emergency override); ABHA number and address on the patient (no ABDM link yet).
- **Pharmacy and stores**: medicine schedules (H, H1, X, narcotic) with prescription rules at the counter,
  the Schedule H1 register and the narcotics ledger; an OT and ward consumables store billed to the
  patient; the biomedical waste register with CBWTF handovers and yearly totals.
- **Wards**: vitals chart with the NEWS2 early-warning score, intake and output, nurse shift handover,
  diet orders with the kitchen list, and doctors' prescription favourites.

Signed legal and clinical records are never edited or deleted; corrections are amendments with a reason.
Marathi wording throughout, the Form F indications and the medicine schedules should be checked by the
hospital before real use.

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

### Money: schemes and claims, GST, day-end cash, accountant export

- **Who pays** for a stay is set on the admit screen and can be changed on the admission by reception, cashier
  or admin: self pay, Ayushman Bharat (PM-JAY), MJPJAY (Maharashtra), private insurance / TPA, or corporate,
  with card or policy number, insurer, TPA and the claim contact. A scheme, insurer or company payer opens a
  draft claim at once. The payer cannot change while a claim is with the payer.
- **Claims** (menu: Claims & schemes) move only in order: Draft → Pre-auth submitted → Pre-auth approved or
  rejected (a rejected pre-auth can be sent again) → Claim submitted (after discharge, with every document
  ticked) → Approved (deductions need a reason) or Rejected → Paid (amount, bank date, UTR). Corporate claims
  may go straight from draft to claim submitted. Each step is on the claim's timeline with who and when.
  Amounts: a scheme claim cannot exceed its package total; an insurer's final claim cannot exceed the bill;
  approvals cannot exceed the claim; payment cannot exceed the approval (a short payment needs a reason, such as TDS).
- **The IPD bill** splits the total between the payer and the patient. What the payer covers is the amount
  claimed while a claim is a draft, the pre-authorised amount once approved, and the approved amount at the end.
  PM-JAY and MJPJAY are cashless: the patient pays nothing and any part of the bill above the package is shown as
  borne by the hospital. For insurance and corporate payers the patient pays what the payer does not cover.
  A rejected claim leaves the whole bill with the patient. The payer's money is recorded on the admission
  (payment kind `INSURER`, mode bank transfer, its own receipt number) and never mixes with the patient's
  deposits. A refund to an insurance patient waits until the insurer's figure is final. Discharge never waits
  for a claim.
- **Package list** (Hospital setup → Scheme packages): the hospital's own codes and amounts per scheme. The demo
  rows are marked *sample rate*: they are made-up figures, not official PM-JAY or MJPJAY rates.
- **GST on pharmacy counter bills.** Each medicine has an HSN code and a GST rate (0, 5, 12 or 18%) on
  Hospital setup → Medicine GST rates. MRP includes GST, so the tax is worked back from the price:
  CGST = SGST = price × rate ÷ (100 + rate) ÷ 2, rounded to the paisa, and the taxable value is the rest, so
  taxable + CGST + SGST equals the price exactly. The bill prints HSN, rate, taxable value, CGST and SGST per line,
  a summary by rate, and the hospital's GSTIN (Hospital setup → Hospital profile & GSTIN). The rate is stored on
  each bill line, so a later change of rate does not alter old bills. The demo's HSN codes and rates are
  **sample values** (most medicines at 5%, the rate for most medicines since 22-09-2025; a few supplements at 12%
  to show a mixed bill), flagged "sample" until someone confirms them, and the demo GSTIN is made up.
- **Medicines issued to an inpatient's bill** are treated as part of the treatment and carry no separate GST lines
  (they show HSN and rate only). **The hospital's accountant must confirm this tax treatment**, and the HSN codes and
  rates, before real use.
- **Day-end cash** (Money → Day-end cash): everyone who takes money (cashier, reception, pharmacist, admin) sees
  their collections of the day by counter (OPD bills, inpatient deposits, payments and refunds, pharmacy counter)
  and mode (cash, UPI, card), enters the opening float and the counted cash, and closes the day; a difference needs
  a reason. **Once a person closes their day, the system refuses any further payment or refund taken by that person
  on that date** (it is not moved to the next day), so the closed figures always equal the cash handed over and
  every receipt keeps the date it was really taken. If money must still be taken, the admin reopens the day with a
  reason (audited), the payment is taken, and the day is closed again. Claim settlements arrive in the bank and are
  not part of a cashier's drawer. The admin sees everyone's day; the report prints with signature lines.
- **Accountant export** (Money → Accountant export, admin and cashier): CSV files that open in Excel (UTF-8 with
  BOM, DD-MM-YYYY dates) for any range up to a year: sales and receipts register, refunds, pharmacy GST summary by
  rate and HSN, and claims; and the day's receipts as Tally XML (Import Data → Vouchers: a Receipt voucher per
  payment, a Payment voucher per refund). Create these ledgers in Tally once, or rename them in
  `accounts/TallyXml.java`: Cash, UPI collections (bank), Card collections (bank), Bank account, OPD fees and services,
  Inpatient deposits (advance), Inpatient bills, Pharmacy sales, Output CGST, Output SGST, PM-JAY claims receivable,
  MJPJAY claims receivable, Insurance / TPA claims receivable, Corporate receivable.
- The owner's dashboard can show `components/ClaimsSummaryCard.tsx` (money with payers, approved and unpaid, paid
  this month, claims older than 30 days), from `GET /api/claims/summary`. The dashboard's own revenue figures count
  money from patients only; scheme and insurer settlements are on that card.

Not in the MVP (later phases): OT, ICU charting, online claim submission to scheme or TPA portals, purchase orders and suppliers,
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
- [PostgreSQL 16](https://www.postgresql.org/download/windows/) on port 5432, with a `medicore` user
  (password `medicore`) and two databases owned by it, `medicore` and `medicore_test`:
  `CREATE USER medicore WITH PASSWORD 'medicore'; CREATE DATABASE medicore OWNER medicore; CREATE DATABASE medicore_test OWNER medicore;`
  (Docker is optional; `docker compose up -d postgres` gives the same on port 5433.)

Check: `java -version`, `mvn -v` and `node -v` should all print versions.

### 2. Point the backend at the database

With PostgreSQL on 5432, set `DB_URL=jdbc:postgresql://localhost:5432/medicore` for the backend and
`TEST_DB_URL=jdbc:postgresql://localhost:5432/medicore_test` for the tests (in IntelliJ: the run
configuration's environment variables; the scripts in `scripts\` already do this).

### 3. Start the backend (terminal 1)

```bash
cd backend
mvn spring-boot:run
```

The first run downloads dependencies, creates the tables and loads the demo data.
It is ready when you see `Started MediCoreApplication`. API docs (set `API_DOCS_ENABLED=true` first): http://localhost:8080/swagger-ui.html

What the app protects against, and the settings a server needs, are in [SECURITY.md](SECURITY.md).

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

or double-click `scripts\run-tests.cmd` (results in `logs\tests.log`). In IntelliJ, right-click
`backend/src/test/java` and choose Run 'All Tests'.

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
| `NEXT_PUBLIC_UI_THEME` (frontend) | `register` | Default screen design: `register` (Register and seal) or `classic` (the first approved design). Docker: `UI_THEME` in `.env` |
| `NEXT_PUBLIC_HOSPITAL_NAME`, `NEXT_PUBLIC_SEAL_INITIALS`, `NEXT_PUBLIC_SEAL_MARATHI`, `NEXT_PUBLIC_SEAL_TOWN` (frontend) | Patil Hospital, PH, पाटील हॉस्पिटल, Chopda | What the sign-in page and its seal say |

### Going back to the old design

The new **Register and seal** design is the default. The first approved design is kept in three ways:

1. **One browser:** *My account → Screen design → Classic*. Takes effect at once, only on that computer.
2. **Everyone:** double-click `scripts\use-classic-design.cmd`, then restart the web app
   (`scripts\use-new-design.cmd` brings the new one back). With Docker, put `UI_THEME=classic` in `.env` and rebuild.
3. **The exact old code:** the git tag `design-classic` is the project as it was before the change
   (`git checkout design-classic`).

See `DESIGN.md` for both designs.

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
  claims/      payer on an admission, scheme packages, claims and their timeline, payer share of the IPD bill
  cashdesk/    day-end cash report and closing
  accounts/    CSV and Tally exports for the accountant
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
