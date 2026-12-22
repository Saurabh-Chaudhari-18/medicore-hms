-- MediCore HMS OPD MVP: doctors, services, patients, appointments, consultations, prescriptions,
-- medicine catalogue, invoices and payments. Every hospital-owned table carries hospital_id.

ALTER TABLE hospitals ADD COLUMN address VARCHAR(300);
ALTER TABLE hospitals ADD COLUMN phone VARCHAR(20);

-- Running numbers per hospital (UHID, tokens, invoice and receipt numbers), incremented atomically.
CREATE TABLE hospital_counters (
    hospital_id  UUID         NOT NULL REFERENCES hospitals(id),
    counter_key  VARCHAR(100) NOT NULL,
    value        BIGINT       NOT NULL,
    PRIMARY KEY (hospital_id, counter_key)
);

CREATE TABLE doctors (
    id                   UUID PRIMARY KEY,
    hospital_id          UUID          NOT NULL REFERENCES hospitals(id),
    user_id              UUID          NOT NULL UNIQUE REFERENCES user_accounts(id),
    department_id        UUID          NOT NULL REFERENCES departments(id),
    full_name            VARCHAR(200)  NOT NULL,
    qualification        VARCHAR(200),
    registration_number  VARCHAR(50),
    fee_new              NUMERIC(10,2) NOT NULL CHECK (fee_new >= 0),
    fee_follow_up        NUMERIC(10,2) NOT NULL CHECK (fee_follow_up >= 0),
    opd_days             VARCHAR(100),
    opd_timings          VARCHAR(100),
    active               BOOLEAN       NOT NULL DEFAULT TRUE,
    created_at           TIMESTAMPTZ   NOT NULL DEFAULT now()
);
CREATE INDEX ix_doctors_hospital ON doctors (hospital_id);

CREATE TABLE service_items (
    id           UUID PRIMARY KEY,
    hospital_id  UUID          NOT NULL REFERENCES hospitals(id),
    name         VARCHAR(150)  NOT NULL,
    price        NUMERIC(10,2) NOT NULL CHECK (price >= 0),
    active       BOOLEAN       NOT NULL DEFAULT TRUE,
    created_at   TIMESTAMPTZ   NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX ux_service_items_name ON service_items (hospital_id, lower(name));

CREATE TABLE patients (
    id                       UUID PRIMARY KEY,
    hospital_id              UUID         NOT NULL REFERENCES hospitals(id),
    uhid                     VARCHAR(20)  NOT NULL,
    first_name               VARCHAR(100) NOT NULL,
    last_name                VARCHAR(100) NOT NULL,
    gender                   VARCHAR(10)  NOT NULL CHECK (gender IN ('MALE', 'FEMALE', 'OTHER')),
    date_of_birth            DATE         NOT NULL,
    phone                    VARCHAR(15)  NOT NULL,
    email                    VARCHAR(255),
    address                  VARCHAR(300),
    city                     VARCHAR(100),
    blood_group              VARCHAR(5),
    emergency_contact_name   VARCHAR(200),
    emergency_contact_phone  VARCHAR(15),
    allergies                VARCHAR(1000),
    medical_history          VARCHAR(2000),
    created_by               UUID,
    created_at               TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at               TIMESTAMPTZ
);
CREATE UNIQUE INDEX ux_patients_uhid ON patients (hospital_id, uhid);
CREATE INDEX ix_patients_phone ON patients (hospital_id, phone);
CREATE INDEX ix_patients_name ON patients (hospital_id, lower(first_name), lower(last_name));
CREATE INDEX ix_patients_created ON patients (hospital_id, created_at);

CREATE TABLE appointments (
    id                UUID PRIMARY KEY,
    hospital_id       UUID        NOT NULL REFERENCES hospitals(id),
    patient_id        UUID        NOT NULL REFERENCES patients(id),
    doctor_id         UUID        NOT NULL REFERENCES doctors(id),
    appointment_date  DATE        NOT NULL,
    appointment_time  TIME,
    walk_in           BOOLEAN     NOT NULL,
    visit_type        VARCHAR(10) NOT NULL CHECK (visit_type IN ('NEW', 'FOLLOW_UP')),
    status            VARCHAR(20) NOT NULL CHECK (status IN ('BOOKED', 'WAITING', 'IN_CONSULTATION', 'COMPLETED', 'CANCELLED')),
    token_number      INTEGER,
    checked_in_at     TIMESTAMPTZ,
    cancel_reason     VARCHAR(300),
    notes             VARCHAR(300),
    version           BIGINT      NOT NULL DEFAULT 0,
    created_by        UUID,
    created_at        TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX ix_appointments_day ON appointments (hospital_id, appointment_date, doctor_id);
CREATE INDEX ix_appointments_patient ON appointments (hospital_id, patient_id);
CREATE UNIQUE INDEX ux_appointments_token ON appointments (hospital_id, doctor_id, appointment_date, token_number)
    WHERE token_number IS NOT NULL;

CREATE TABLE medicines (
    id           UUID PRIMARY KEY,
    hospital_id  UUID         NOT NULL REFERENCES hospitals(id),
    name         VARCHAR(150) NOT NULL,
    form         VARCHAR(30)  NOT NULL,
    strength     VARCHAR(50),
    active       BOOLEAN      NOT NULL DEFAULT TRUE
);
CREATE INDEX ix_medicines_name ON medicines (hospital_id, lower(name));

CREATE TABLE consultations (
    id                UUID PRIMARY KEY,
    hospital_id       UUID          NOT NULL REFERENCES hospitals(id),
    appointment_id    UUID          NOT NULL UNIQUE REFERENCES appointments(id),
    patient_id        UUID          NOT NULL REFERENCES patients(id),
    doctor_id         UUID          NOT NULL REFERENCES doctors(id),
    status            VARCHAR(10)   NOT NULL CHECK (status IN ('DRAFT', 'FINALIZED')),
    symptoms          VARCHAR(2000),
    temperature_c     NUMERIC(4,1),
    pulse             INTEGER,
    bp_systolic       INTEGER,
    bp_diastolic      INTEGER,
    respiratory_rate  INTEGER,
    spo2              INTEGER,
    weight_kg         NUMERIC(5,1),
    height_cm         NUMERIC(5,1),
    clinical_notes    VARCHAR(4000),
    diagnosis         VARCHAR(1000),
    treatment_plan    VARCHAR(2000),
    follow_up_date    DATE,
    lab_tests         VARCHAR(1000),
    amendment_count   INTEGER       NOT NULL DEFAULT 0,
    finalized_at      TIMESTAMPTZ,
    version           BIGINT        NOT NULL DEFAULT 0,
    created_at        TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at        TIMESTAMPTZ
);
CREATE INDEX ix_consultations_patient ON consultations (hospital_id, patient_id);

CREATE TABLE prescription_items (
    id               UUID PRIMARY KEY,
    hospital_id      UUID         NOT NULL REFERENCES hospitals(id),
    consultation_id  UUID         NOT NULL REFERENCES consultations(id),
    medicine_id      UUID,
    medicine_name    VARCHAR(200) NOT NULL,
    dose             VARCHAR(50),
    frequency        VARCHAR(50),
    duration         VARCHAR(50),
    instructions     VARCHAR(200),
    sort_order       INTEGER      NOT NULL
);
CREATE INDEX ix_prescription_items_consultation ON prescription_items (consultation_id);

-- A finalized consultation is never overwritten: each correction keeps the previous version here.
CREATE TABLE consultation_amendments (
    id                UUID PRIMARY KEY,
    hospital_id       UUID           NOT NULL REFERENCES hospitals(id),
    consultation_id   UUID           NOT NULL REFERENCES consultations(id),
    amended_by        UUID           NOT NULL,
    amended_by_name   VARCHAR(200)   NOT NULL,
    reason            VARCHAR(500)   NOT NULL,
    previous_version  VARCHAR(20000) NOT NULL,
    created_at        TIMESTAMPTZ    NOT NULL DEFAULT now()
);
CREATE INDEX ix_consultation_amendments ON consultation_amendments (consultation_id);

CREATE TABLE invoices (
    id                     UUID PRIMARY KEY,
    hospital_id            UUID          NOT NULL REFERENCES hospitals(id),
    invoice_number         VARCHAR(30)   NOT NULL,
    appointment_id         UUID          NOT NULL UNIQUE REFERENCES appointments(id),
    patient_id             UUID          NOT NULL REFERENCES patients(id),
    subtotal               NUMERIC(10,2) NOT NULL,
    discount_amount        NUMERIC(10,2) NOT NULL DEFAULT 0,
    discount_status        VARCHAR(10)   NOT NULL CHECK (discount_status IN ('NONE', 'PENDING', 'APPROVED', 'REJECTED')),
    discount_reason        VARCHAR(300),
    discount_requested_by  UUID,
    discount_decided_by    UUID,
    total_amount           NUMERIC(10,2) NOT NULL,
    paid_amount            NUMERIC(10,2) NOT NULL DEFAULT 0,
    status                 VARCHAR(20)   NOT NULL CHECK (status IN ('UNPAID', 'PARTIALLY_PAID', 'PAID')),
    version                BIGINT        NOT NULL DEFAULT 0,
    created_by             UUID,
    created_at             TIMESTAMPTZ   NOT NULL DEFAULT now(),
    CHECK (paid_amount <= total_amount)
);
CREATE UNIQUE INDEX ux_invoices_number ON invoices (hospital_id, invoice_number);
CREATE INDEX ix_invoices_created ON invoices (hospital_id, created_at);

CREATE TABLE invoice_lines (
    id               UUID PRIMARY KEY,
    hospital_id      UUID          NOT NULL REFERENCES hospitals(id),
    invoice_id       UUID          NOT NULL REFERENCES invoices(id),
    line_type        VARCHAR(20)   NOT NULL CHECK (line_type IN ('CONSULTATION', 'SERVICE')),
    service_item_id  UUID,
    description      VARCHAR(200)  NOT NULL,
    quantity         INTEGER       NOT NULL CHECK (quantity > 0),
    unit_price       NUMERIC(10,2) NOT NULL,
    amount           NUMERIC(10,2) NOT NULL,
    created_at       TIMESTAMPTZ   NOT NULL DEFAULT now()
);
CREATE INDEX ix_invoice_lines_invoice ON invoice_lines (invoice_id);

-- Payments are append-only. The idempotency key stops a retried request from charging twice.
CREATE TABLE payments (
    id               UUID PRIMARY KEY,
    hospital_id      UUID          NOT NULL REFERENCES hospitals(id),
    invoice_id       UUID          NOT NULL REFERENCES invoices(id),
    receipt_number   VARCHAR(30)   NOT NULL,
    amount           NUMERIC(10,2) NOT NULL CHECK (amount > 0),
    mode             VARCHAR(10)   NOT NULL CHECK (mode IN ('CASH', 'UPI', 'CARD')),
    reference        VARCHAR(100),
    idempotency_key  VARCHAR(64)   NOT NULL,
    received_by      UUID          NOT NULL,
    received_at      TIMESTAMPTZ   NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX ux_payments_receipt ON payments (hospital_id, receipt_number);
CREATE UNIQUE INDEX ux_payments_idempotency ON payments (hospital_id, idempotency_key);
CREATE INDEX ix_payments_received ON payments (hospital_id, received_at);
CREATE INDEX ix_payments_invoice ON payments (invoice_id);
