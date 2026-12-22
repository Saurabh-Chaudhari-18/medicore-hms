-- Inpatients (IPD), laboratory and pharmacy.
-- Same rules as before: every row carries hospital_id and every query is scoped by it.

-- New staff roles: nurse, lab technician, pharmacist.
ALTER TABLE user_accounts DROP CONSTRAINT IF EXISTS user_accounts_role_check;
ALTER TABLE user_accounts ADD CONSTRAINT user_accounts_role_check
    CHECK (role IN ('ADMIN', 'RECEPTIONIST', 'DOCTOR', 'CASHIER', 'NURSE', 'LAB_TECH', 'PHARMACIST'));

-- OPD bills can now carry lab tests and medicines as well.
ALTER TABLE invoice_lines DROP CONSTRAINT IF EXISTS invoice_lines_line_type_check;
ALTER TABLE invoice_lines ADD CONSTRAINT invoice_lines_line_type_check
    CHECK (line_type IN ('CONSULTATION', 'SERVICE', 'LAB', 'PHARMACY'));

-- ---------------------------------------------------------------- IPD

CREATE TABLE wards (
    id           UUID PRIMARY KEY,
    hospital_id  UUID          NOT NULL REFERENCES hospitals(id),
    name         VARCHAR(100)  NOT NULL,
    ward_type    VARCHAR(20)   NOT NULL CHECK (ward_type IN ('GENERAL', 'SEMI_PRIVATE', 'PRIVATE', 'ICU')),
    daily_rate   NUMERIC(10,2) NOT NULL CHECK (daily_rate >= 0),
    floor        VARCHAR(30),
    sort_order   INTEGER       NOT NULL DEFAULT 0
);
CREATE UNIQUE INDEX ux_wards_name ON wards (hospital_id, lower(name));

CREATE TABLE beds (
    id                    UUID PRIMARY KEY,
    hospital_id           UUID        NOT NULL REFERENCES hospitals(id),
    ward_id               UUID        NOT NULL REFERENCES wards(id),
    code                  VARCHAR(20) NOT NULL,
    status                VARCHAR(20) NOT NULL DEFAULT 'FREE'
                          CHECK (status IN ('FREE', 'OCCUPIED', 'CLEANING', 'BLOCKED')),
    current_admission_id  UUID,
    sort_order            INTEGER     NOT NULL DEFAULT 0
);
CREATE UNIQUE INDEX ux_beds_code ON beds (hospital_id, code);

CREATE TABLE admissions (
    id                     UUID PRIMARY KEY,
    hospital_id            UUID         NOT NULL REFERENCES hospitals(id),
    admission_number       VARCHAR(30)  NOT NULL,
    patient_id             UUID         NOT NULL REFERENCES patients(id),
    doctor_id              UUID         NOT NULL REFERENCES doctors(id),
    bed_id                 UUID         NOT NULL REFERENCES beds(id),
    status                 VARCHAR(20)  NOT NULL DEFAULT 'ADMITTED' CHECK (status IN ('ADMITTED', 'DISCHARGED')),
    admitted_at            TIMESTAMPTZ  NOT NULL,
    reason                 VARCHAR(500) NOT NULL,
    provisional_diagnosis  VARCHAR(300),
    attendant_name         VARCHAR(150),
    attendant_phone        VARCHAR(15),
    discharged_at          TIMESTAMPTZ,
    final_diagnosis        VARCHAR(300),
    course_in_hospital     TEXT,
    discharge_advice       TEXT,
    condition_at_discharge VARCHAR(100),
    follow_up_date         DATE,
    discharged_by          UUID,
    created_by             UUID,
    version                BIGINT       NOT NULL DEFAULT 0
);
CREATE UNIQUE INDEX ux_admissions_number ON admissions (hospital_id, admission_number);
-- A patient can hold only one open admission at a time.
CREATE UNIQUE INDEX ux_admissions_open_patient ON admissions (hospital_id, patient_id) WHERE status = 'ADMITTED';
CREATE INDEX ix_admissions_status ON admissions (hospital_id, status);

-- Each stretch of time in one bed, so a transfer charges the right ward rate for each part of the stay.
CREATE TABLE bed_stays (
    id            UUID PRIMARY KEY,
    hospital_id   UUID          NOT NULL REFERENCES hospitals(id),
    admission_id  UUID          NOT NULL REFERENCES admissions(id),
    bed_id        UUID          NOT NULL REFERENCES beds(id),
    daily_rate    NUMERIC(10,2) NOT NULL,
    from_at       TIMESTAMPTZ   NOT NULL,
    to_at         TIMESTAMPTZ
);
CREATE INDEX ix_bed_stays_admission ON bed_stays (admission_id);

CREATE TABLE ipd_notes (
    id            UUID PRIMARY KEY,
    hospital_id   UUID         NOT NULL REFERENCES hospitals(id),
    admission_id  UUID         NOT NULL REFERENCES admissions(id),
    kind          VARCHAR(20)  NOT NULL CHECK (kind IN ('DOCTOR_ROUND', 'NURSING')),
    author_id     UUID         NOT NULL,
    note          TEXT,
    temperature_c NUMERIC(4,1),
    pulse         INTEGER,
    bp_systolic   INTEGER,
    bp_diastolic  INTEGER,
    spo2          INTEGER,
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX ix_ipd_notes_admission ON ipd_notes (admission_id, created_at DESC);

-- Charges other than the bed itself: procedures, services, lab tests and medicines given on the ward.
CREATE TABLE ipd_charges (
    id            UUID PRIMARY KEY,
    hospital_id   UUID          NOT NULL REFERENCES hospitals(id),
    admission_id  UUID          NOT NULL REFERENCES admissions(id),
    category      VARCHAR(20)   NOT NULL CHECK (category IN ('SERVICE', 'PROCEDURE', 'LAB', 'PHARMACY', 'DOCTOR_VISIT')),
    description   VARCHAR(200)  NOT NULL,
    quantity      INTEGER       NOT NULL CHECK (quantity > 0),
    unit_price    NUMERIC(10,2) NOT NULL CHECK (unit_price >= 0),
    amount        NUMERIC(12,2) NOT NULL,
    source_id     UUID,
    created_by    UUID,
    created_at    TIMESTAMPTZ   NOT NULL DEFAULT now()
);
CREATE INDEX ix_ipd_charges_admission ON ipd_charges (admission_id);

-- Advance deposits and final payments against an admission.
CREATE TABLE ipd_payments (
    id               UUID PRIMARY KEY,
    hospital_id      UUID          NOT NULL REFERENCES hospitals(id),
    admission_id     UUID          NOT NULL REFERENCES admissions(id),
    receipt_number   VARCHAR(30)   NOT NULL,
    kind             VARCHAR(10)   NOT NULL CHECK (kind IN ('DEPOSIT', 'PAYMENT')),
    amount           NUMERIC(12,2) NOT NULL CHECK (amount > 0),
    mode             VARCHAR(10)   NOT NULL CHECK (mode IN ('CASH', 'UPI', 'CARD')),
    reference        VARCHAR(100),
    idempotency_key  VARCHAR(64)   NOT NULL,
    received_by      UUID          NOT NULL,
    received_at      TIMESTAMPTZ   NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX ux_ipd_payments_receipt ON ipd_payments (hospital_id, receipt_number);
CREATE UNIQUE INDEX ux_ipd_payments_idempotency ON ipd_payments (hospital_id, idempotency_key);
CREATE INDEX ix_ipd_payments_admission ON ipd_payments (admission_id);

-- ---------------------------------------------------------------- Laboratory

CREATE TABLE lab_tests (
    id           UUID PRIMARY KEY,
    hospital_id  UUID          NOT NULL REFERENCES hospitals(id),
    code         VARCHAR(20)   NOT NULL,
    name         VARCHAR(150)  NOT NULL,
    sample_type  VARCHAR(50)   NOT NULL,
    price        NUMERIC(10,2) NOT NULL CHECK (price >= 0),
    turnaround_hours INTEGER   NOT NULL DEFAULT 4,
    active       BOOLEAN       NOT NULL DEFAULT TRUE,
    sort_order   INTEGER       NOT NULL DEFAULT 0
);
CREATE UNIQUE INDEX ux_lab_tests_code ON lab_tests (hospital_id, code);

CREATE TABLE lab_test_parameters (
    id          UUID PRIMARY KEY,
    hospital_id UUID          NOT NULL REFERENCES hospitals(id),
    test_id     UUID          NOT NULL REFERENCES lab_tests(id),
    name        VARCHAR(100)  NOT NULL,
    unit        VARCHAR(30),
    ref_low     NUMERIC(12,3),
    ref_high    NUMERIC(12,3),
    ref_text    VARCHAR(100),
    sort_order  INTEGER       NOT NULL DEFAULT 0
);
CREATE INDEX ix_lab_test_parameters_test ON lab_test_parameters (test_id, sort_order);

CREATE TABLE lab_orders (
    id               UUID PRIMARY KEY,
    hospital_id      UUID         NOT NULL REFERENCES hospitals(id),
    order_number     VARCHAR(30)  NOT NULL,
    patient_id       UUID         NOT NULL REFERENCES patients(id),
    doctor_id        UUID         REFERENCES doctors(id),
    consultation_id  UUID         REFERENCES consultations(id),
    admission_id     UUID         REFERENCES admissions(id),
    status           VARCHAR(20)  NOT NULL DEFAULT 'ORDERED'
                     CHECK (status IN ('ORDERED', 'COLLECTED', 'COMPLETED', 'CANCELLED')),
    priority         VARCHAR(10)  NOT NULL DEFAULT 'ROUTINE' CHECK (priority IN ('ROUTINE', 'URGENT')),
    ordered_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    collected_at     TIMESTAMPTZ,
    collected_by     UUID,
    completed_at     TIMESTAMPTZ,
    completed_by     UUID,
    version          BIGINT       NOT NULL DEFAULT 0
);
CREATE UNIQUE INDEX ux_lab_orders_number ON lab_orders (hospital_id, order_number);
CREATE UNIQUE INDEX ux_lab_orders_consultation ON lab_orders (consultation_id) WHERE consultation_id IS NOT NULL;
CREATE INDEX ix_lab_orders_status ON lab_orders (hospital_id, status, ordered_at);
CREATE INDEX ix_lab_orders_patient ON lab_orders (hospital_id, patient_id);

CREATE TABLE lab_order_items (
    id         UUID PRIMARY KEY,
    hospital_id UUID          NOT NULL REFERENCES hospitals(id),
    order_id   UUID          NOT NULL REFERENCES lab_orders(id),
    test_id    UUID          REFERENCES lab_tests(id),
    test_name  VARCHAR(150)  NOT NULL,
    price      NUMERIC(10,2) NOT NULL DEFAULT 0,
    remarks    VARCHAR(500),
    sort_order INTEGER       NOT NULL DEFAULT 0
);
CREATE INDEX ix_lab_order_items_order ON lab_order_items (order_id, sort_order);

CREATE TABLE lab_results (
    id              UUID PRIMARY KEY,
    hospital_id     UUID          NOT NULL REFERENCES hospitals(id),
    order_item_id   UUID          NOT NULL REFERENCES lab_order_items(id),
    parameter_id    UUID          REFERENCES lab_test_parameters(id),
    parameter_name  VARCHAR(100)  NOT NULL,
    value           VARCHAR(100)  NOT NULL,
    unit            VARCHAR(30),
    ref_range       VARCHAR(100),
    flag            VARCHAR(10)   NOT NULL DEFAULT 'NORMAL' CHECK (flag IN ('LOW', 'HIGH', 'NORMAL', 'ABNORMAL')),
    sort_order      INTEGER       NOT NULL DEFAULT 0
);
CREATE INDEX ix_lab_results_item ON lab_results (order_item_id, sort_order);

-- ---------------------------------------------------------------- Pharmacy

ALTER TABLE medicines ADD COLUMN mrp NUMERIC(10,2) NOT NULL DEFAULT 0;
ALTER TABLE medicines ADD COLUMN reorder_level INTEGER NOT NULL DEFAULT 50;

CREATE TABLE medicine_batches (
    id              UUID PRIMARY KEY,
    hospital_id     UUID          NOT NULL REFERENCES hospitals(id),
    medicine_id     UUID          NOT NULL REFERENCES medicines(id),
    batch_number    VARCHAR(40)   NOT NULL,
    expiry_date     DATE          NOT NULL,
    quantity        INTEGER       NOT NULL CHECK (quantity >= 0),
    mrp             NUMERIC(10,2) NOT NULL CHECK (mrp >= 0),
    purchase_price  NUMERIC(10,2) NOT NULL CHECK (purchase_price >= 0),
    supplier        VARCHAR(150),
    received_at     TIMESTAMPTZ   NOT NULL DEFAULT now(),
    version         BIGINT        NOT NULL DEFAULT 0
);
CREATE UNIQUE INDEX ux_medicine_batches ON medicine_batches (hospital_id, medicine_id, batch_number);
CREATE INDEX ix_medicine_batches_stock ON medicine_batches (hospital_id, medicine_id, expiry_date);

CREATE TABLE pharmacy_sales (
    id               UUID PRIMARY KEY,
    hospital_id      UUID          NOT NULL REFERENCES hospitals(id),
    sale_number      VARCHAR(30)   NOT NULL,
    patient_id       UUID          REFERENCES patients(id),
    customer_name    VARCHAR(150),
    consultation_id  UUID          REFERENCES consultations(id),
    admission_id     UUID          REFERENCES admissions(id),
    total            NUMERIC(12,2) NOT NULL,
    payment_mode     VARCHAR(10)   CHECK (payment_mode IN ('CASH', 'UPI', 'CARD')),
    payment_reference VARCHAR(100),
    charged_to_admission BOOLEAN   NOT NULL DEFAULT FALSE,
    idempotency_key  VARCHAR(64)   NOT NULL,
    created_by       UUID          NOT NULL,
    created_at       TIMESTAMPTZ   NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX ux_pharmacy_sales_number ON pharmacy_sales (hospital_id, sale_number);
CREATE UNIQUE INDEX ux_pharmacy_sales_idempotency ON pharmacy_sales (hospital_id, idempotency_key);
CREATE INDEX ix_pharmacy_sales_consultation ON pharmacy_sales (consultation_id);

CREATE TABLE pharmacy_sale_lines (
    id            UUID PRIMARY KEY,
    hospital_id   UUID          NOT NULL REFERENCES hospitals(id),
    sale_id       UUID          NOT NULL REFERENCES pharmacy_sales(id),
    medicine_id   UUID          NOT NULL REFERENCES medicines(id),
    medicine_name VARCHAR(200)  NOT NULL,
    batch_id      UUID          NOT NULL REFERENCES medicine_batches(id),
    batch_number  VARCHAR(40)   NOT NULL,
    expiry_date   DATE          NOT NULL,
    quantity      INTEGER       NOT NULL CHECK (quantity > 0),
    unit_price    NUMERIC(10,2) NOT NULL,
    amount        NUMERIC(12,2) NOT NULL
);
CREATE INDEX ix_pharmacy_sale_lines_sale ON pharmacy_sale_lines (sale_id);

-- Every change to stock, so the on-hand figure can always be explained.
CREATE TABLE stock_movements (
    id          UUID PRIMARY KEY,
    hospital_id UUID         NOT NULL REFERENCES hospitals(id),
    batch_id    UUID         NOT NULL REFERENCES medicine_batches(id),
    change      INTEGER      NOT NULL,
    reason      VARCHAR(20)  NOT NULL CHECK (reason IN ('RECEIPT', 'SALE', 'ADJUSTMENT')),
    reference_id UUID,
    note        VARCHAR(200),
    created_by  UUID,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX ix_stock_movements_batch ON stock_movements (batch_id, created_at);
