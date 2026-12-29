-- Radiology (X-ray and ultrasound) and the PC&PNDT Form F for every ultrasound on a pregnant woman.
-- Same rules as before: every row carries hospital_id and every query is scoped by it. A signed report and a
-- finished Form F are never overwritten: corrections keep the version they replaced in clinical_amendments.

-- A walk-in or referred study is billed on an OPD bill that has no doctor's visit behind it.
ALTER TABLE invoices ALTER COLUMN appointment_id DROP NOT NULL;

-- OPD bills and inpatient bills can carry imaging.
ALTER TABLE invoice_lines DROP CONSTRAINT IF EXISTS invoice_lines_line_type_check;
ALTER TABLE invoice_lines ADD CONSTRAINT invoice_lines_line_type_check
    CHECK (line_type IN ('CONSULTATION', 'SERVICE', 'LAB', 'PHARMACY', 'RADIOLOGY'));
ALTER TABLE ipd_charges DROP CONSTRAINT IF EXISTS ipd_charges_category_check;
ALTER TABLE ipd_charges ADD CONSTRAINT ipd_charges_category_check
    CHECK (category IN ('SERVICE', 'PROCEDURE', 'LAB', 'PHARMACY', 'DOCTOR_VISIT', 'OT', 'RADIOLOGY'));
-- A study goes on the inpatient bill exactly once.
CREATE UNIQUE INDEX ux_ipd_charges_radiology_source ON ipd_charges (hospital_id, source_id) WHERE category = 'RADIOLOGY';

-- The hospital's PC&PNDT registration (printed on every Form F) and where the monthly report goes.
CREATE TABLE radiology_settings (
    hospital_id                 UUID PRIMARY KEY REFERENCES hospitals(id),
    pcpndt_registration_number  VARCHAR(60),
    appropriate_authority       VARCHAR(300),
    updated_by                  UUID,
    updated_at                  TIMESTAMPTZ
);

-- The imaging catalogue, per hospital, with each study's normal-report template.
CREATE TABLE imaging_studies (
    id                   UUID PRIMARY KEY,
    hospital_id          UUID          NOT NULL REFERENCES hospitals(id),
    name                 VARCHAR(150)  NOT NULL,
    modality             VARCHAR(10)   NOT NULL CHECK (modality IN ('XRAY', 'USG', 'OTHER')),
    price                NUMERIC(10,2) NOT NULL CHECK (price >= 0),
    obstetric            BOOLEAN       NOT NULL DEFAULT FALSE,
    template_findings    VARCHAR(4000),
    template_impression  VARCHAR(1000),
    active               BOOLEAN       NOT NULL DEFAULT TRUE,
    sort_order           INTEGER       NOT NULL DEFAULT 0,
    created_at           TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at           TIMESTAMPTZ,
    -- Only an ultrasound can be an obstetric ultrasound.
    CHECK (NOT obstetric OR modality = 'USG')
);
CREATE UNIQUE INDEX ux_imaging_studies_name ON imaging_studies (hospital_id, lower(name));

-- One row per study ordered: from an OPD consultation, on an admission, or booked at reception (walk-in or referred).
CREATE TABLE imaging_orders (
    id                        UUID PRIMARY KEY,
    hospital_id               UUID          NOT NULL REFERENCES hospitals(id),
    order_number              VARCHAR(30)   NOT NULL,
    patient_id                UUID          NOT NULL REFERENCES patients(id),
    study_id                  UUID          NOT NULL REFERENCES imaging_studies(id),
    study_name                VARCHAR(150)  NOT NULL,
    modality                  VARCHAR(10)   NOT NULL CHECK (modality IN ('XRAY', 'USG', 'OTHER')),
    obstetric                 BOOLEAN       NOT NULL,
    price                     NUMERIC(10,2) NOT NULL CHECK (price >= 0),
    source                    VARCHAR(10)   NOT NULL CHECK (source IN ('OPD', 'IPD', 'WALK_IN')),
    consultation_id           UUID          REFERENCES consultations(id),
    admission_id              UUID          REFERENCES admissions(id),
    ordering_doctor_id        UUID          REFERENCES doctors(id),
    referring_doctor_name     VARCHAR(200),
    referring_doctor_address  VARCHAR(300),
    self_referred             BOOLEAN       NOT NULL DEFAULT FALSE,
    clinical_note             VARCHAR(500),
    urgent                    BOOLEAN       NOT NULL DEFAULT FALSE,
    status                    VARCHAR(10)   NOT NULL DEFAULT 'ORDERED' CHECK (status IN ('ORDERED', 'PERFORMED', 'REPORTED')),
    ordered_by                UUID          NOT NULL,
    ordered_at                TIMESTAMPTZ   NOT NULL DEFAULT now(),
    performed_by              UUID,
    performed_at              TIMESTAMPTZ,
    performing_doctor_id      UUID          REFERENCES doctors(id),
    invoice_id                UUID          REFERENCES invoices(id),
    ipd_charged               BOOLEAN       NOT NULL DEFAULT FALSE,
    findings                  VARCHAR(8000),
    impression                VARCHAR(2000),
    report_saved_at           TIMESTAMPTZ,
    reported_by               UUID,
    reporting_doctor_id       UUID          REFERENCES doctors(id),
    signed_at                 TIMESTAMPTZ,
    amendment_count           INTEGER       NOT NULL DEFAULT 0,
    version                   BIGINT        NOT NULL DEFAULT 0,
    CHECK (source <> 'OPD' OR consultation_id IS NOT NULL),
    CHECK (source <> 'IPD' OR admission_id IS NOT NULL)
);
CREATE UNIQUE INDEX ux_imaging_orders_number ON imaging_orders (hospital_id, order_number);
CREATE INDEX ix_imaging_orders_status ON imaging_orders (hospital_id, status, ordered_at);
CREATE INDEX ix_imaging_orders_patient ON imaging_orders (hospital_id, patient_id);
CREATE INDEX ix_imaging_orders_consultation ON imaging_orders (consultation_id) WHERE consultation_id IS NOT NULL;
CREATE INDEX ix_imaging_orders_admission ON imaging_orders (admission_id) WHERE admission_id IS NOT NULL;

-- ---------------------------------------------------------------- PC&PNDT Form F

-- One Form F per obstetric ultrasound. The serial number is the hospital's own yearly serial (FF/2026-27/0001),
-- given when the woman's declaration is recorded. Section C (invasive procedures) is not done at this hospital.
CREATE TABLE form_f (
    id                          UUID PRIMARY KEY,
    hospital_id                 UUID          NOT NULL REFERENCES hospitals(id),
    order_id                    UUID          NOT NULL UNIQUE REFERENCES imaging_orders(id),
    patient_id                  UUID          NOT NULL REFERENCES patients(id),
    pregnancy_id                UUID          REFERENCES pregnancies(id),
    serial_number               VARCHAR(30),
    status                      VARCHAR(10)   NOT NULL DEFAULT 'DRAFT' CHECK (status IN ('DRAFT', 'FINISHED')),
    -- Section A
    hospital_name               VARCHAR(200),
    hospital_address            VARCHAR(400),
    pcpndt_registration_number  VARCHAR(60),
    patient_name                VARCHAR(200),
    patient_age                 INTEGER       CHECK (patient_age BETWEEN 10 AND 70),
    relative_relation           VARCHAR(10)   CHECK (relative_relation IN ('HUSBAND', 'FATHER')),
    relative_name               VARCHAR(200),
    address                     VARCHAR(400),
    phone                       VARCHAR(15),
    living_sons                 INTEGER       CHECK (living_sons BETWEEN 0 AND 15),
    living_daughters            INTEGER       CHECK (living_daughters BETWEEN 0 AND 15),
    children                    TEXT          NOT NULL DEFAULT '[]',
    self_referred               BOOLEAN       NOT NULL DEFAULT FALSE,
    referring_doctor_name       VARCHAR(200),
    referring_doctor_address    VARCHAR(300),
    lmp                         DATE,
    weeks_of_pregnancy          INTEGER       CHECK (weeks_of_pregnancy BETWEEN 0 AND 45),
    days_of_pregnancy           INTEGER       CHECK (days_of_pregnancy BETWEEN 0 AND 6),
    -- The woman's declaration, signed on paper before the scan
    declaration_signed          BOOLEAN       NOT NULL DEFAULT FALSE,
    declaration_at              TIMESTAMPTZ,
    declaration_witness         VARCHAR(200),
    declaration_language        VARCHAR(5)    CHECK (declaration_language IN ('en', 'mr')),
    declaration_recorded_by     UUID,
    -- Section B (non-invasive)
    performing_doctor_id        UUID          REFERENCES doctors(id),
    performing_doctor_name      VARCHAR(200),
    performing_doctor_registration VARCHAR(50),
    indications                 VARCHAR(100),
    procedure_done              VARCHAR(200),
    performed_on                DATE,
    result                      VARCHAR(2000),
    mtp_advised                 BOOLEAN,
    -- The doctor's declaration, after the scan
    doctor_declaration          BOOLEAN       NOT NULL DEFAULT FALSE,
    doctor_declaration_at       TIMESTAMPTZ,
    created_by                  UUID          NOT NULL,
    created_at                  TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at                  TIMESTAMPTZ,
    finished_by                 UUID,
    finished_at                 TIMESTAMPTZ,
    amendment_count             INTEGER       NOT NULL DEFAULT 0,
    version                     BIGINT        NOT NULL DEFAULT 0,
    CHECK (status <> 'FINISHED' OR (declaration_signed AND doctor_declaration AND serial_number IS NOT NULL))
);
CREATE UNIQUE INDEX ux_form_f_serial ON form_f (hospital_id, serial_number) WHERE serial_number IS NOT NULL;
CREATE INDEX ix_form_f_declared ON form_f (hospital_id, declaration_at);
CREATE INDEX ix_form_f_patient ON form_f (hospital_id, patient_id);

-- A Form F must be kept for at least two years: the database refuses to delete one.
CREATE FUNCTION form_f_no_delete() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION 'A Form F is a statutory record and cannot be deleted';
END;
$$ LANGUAGE plpgsql;
CREATE TRIGGER tr_form_f_no_delete BEFORE DELETE ON form_f FOR EACH ROW EXECUTE FUNCTION form_f_no_delete();

-- The monthly report of all Form Fs, sent to the Appropriate Authority by the 5th of the next month.
CREATE TABLE form_f_monthly_reports (
    id            UUID PRIMARY KEY,
    hospital_id   UUID         NOT NULL REFERENCES hospitals(id),
    report_month  DATE         NOT NULL,
    form_count    INTEGER      NOT NULL,
    sent_on       DATE         NOT NULL,
    reference     VARCHAR(200),
    recorded_by   UUID         NOT NULL,
    recorded_at   TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX ux_form_f_monthly_reports ON form_f_monthly_reports (hospital_id, report_month);
