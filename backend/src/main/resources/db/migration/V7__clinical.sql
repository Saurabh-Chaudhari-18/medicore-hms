-- Clinical modules: operation theatre, maternity, ICU chart and the nursing medication chart (MAR).
-- Same rules as before: every row carries hospital_id and every query is scoped by it.
-- Clinical records are never overwritten silently: a correction keeps the version it replaced in
-- clinical_amendments, with who, when and why.

-- An operation theatre charge can now go on the inpatient bill.
ALTER TABLE ipd_charges DROP CONSTRAINT IF EXISTS ipd_charges_category_check;
ALTER TABLE ipd_charges ADD CONSTRAINT ipd_charges_category_check
    CHECK (category IN ('SERVICE', 'PROCEDURE', 'LAB', 'PHARMACY', 'DOCTOR_VISIT', 'OT'));
-- A surgery's theatre charge goes on the bill exactly once.
CREATE UNIQUE INDEX ux_ipd_charges_ot_source ON ipd_charges (hospital_id, source_id) WHERE category = 'OT';

-- Corrections to finalised clinical records (operation notes, delivery records, antenatal visits, ICU entries).
CREATE TABLE clinical_amendments (
    id               UUID PRIMARY KEY,
    hospital_id      UUID          NOT NULL REFERENCES hospitals(id),
    entity_type      VARCHAR(30)   NOT NULL,
    entity_id        UUID          NOT NULL,
    amended_by       UUID          NOT NULL,
    amended_by_name  VARCHAR(200)  NOT NULL,
    reason           VARCHAR(500)  NOT NULL,
    previous_version TEXT          NOT NULL,
    created_at       TIMESTAMPTZ   NOT NULL DEFAULT now()
);
CREATE INDEX ix_clinical_amendments_entity ON clinical_amendments (hospital_id, entity_type, entity_id, created_at DESC);

-- ---------------------------------------------------------------- Operation theatre

CREATE TABLE ot_rooms (
    id           UUID PRIMARY KEY,
    hospital_id  UUID         NOT NULL REFERENCES hospitals(id),
    name         VARCHAR(60)  NOT NULL,
    description  VARCHAR(200),
    active       BOOLEAN      NOT NULL DEFAULT TRUE,
    sort_order   INTEGER      NOT NULL DEFAULT 0
);
CREATE UNIQUE INDEX ux_ot_rooms_name ON ot_rooms (hospital_id, lower(name));

CREATE TABLE ot_procedures (
    id                UUID PRIMARY KEY,
    hospital_id       UUID          NOT NULL REFERENCES hospitals(id),
    name              VARCHAR(150)  NOT NULL,
    speciality        VARCHAR(100)  NOT NULL,
    typical_minutes   INTEGER       NOT NULL CHECK (typical_minutes BETWEEN 5 AND 720),
    default_charge    NUMERIC(10,2) NOT NULL CHECK (default_charge >= 0),
    active            BOOLEAN       NOT NULL DEFAULT TRUE,
    created_at        TIMESTAMPTZ   NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX ux_ot_procedures_name ON ot_procedures (hospital_id, lower(name));

CREATE TABLE surgeries (
    id                    UUID PRIMARY KEY,
    hospital_id           UUID          NOT NULL REFERENCES hospitals(id),
    surgery_number        VARCHAR(30)   NOT NULL,
    patient_id            UUID          NOT NULL REFERENCES patients(id),
    admission_id          UUID          REFERENCES admissions(id),
    ot_room_id            UUID          NOT NULL REFERENCES ot_rooms(id),
    procedure_id          UUID          NOT NULL REFERENCES ot_procedures(id),
    planned_procedure     VARCHAR(200)  NOT NULL,
    scheduled_date        DATE          NOT NULL,
    start_time            TIME          NOT NULL,
    expected_minutes      INTEGER       NOT NULL CHECK (expected_minutes BETWEEN 5 AND 720),
    surgeon_id            UUID          NOT NULL REFERENCES doctors(id),
    assistant_name        VARCHAR(150),
    anaesthetist_name     VARCHAR(150),
    anaesthesia_type      VARCHAR(20)   NOT NULL
                          CHECK (anaesthesia_type IN ('GENERAL', 'SPINAL', 'EPIDURAL', 'COMBINED_SPINAL_EPIDURAL',
                                                      'REGIONAL_BLOCK', 'LOCAL', 'SEDATION')),
    priority              VARCHAR(10)   NOT NULL CHECK (priority IN ('ELECTIVE', 'EMERGENCY')),
    status                VARCHAR(12)   NOT NULL DEFAULT 'SCHEDULED'
                          CHECK (status IN ('SCHEDULED', 'IN_THEATRE', 'COMPLETED', 'CANCELLED')),
    pre_op_diagnosis      VARCHAR(300),
    charge_amount         NUMERIC(10,2) NOT NULL CHECK (charge_amount >= 0),
    consent_given_by      VARCHAR(150),
    consent_relationship  VARCHAR(40),
    consent_at            TIMESTAMPTZ,
    consent_witness       VARCHAR(150),
    consent_recorded_by   UUID,
    started_at            TIMESTAMPTZ,
    completed_at          TIMESTAMPTZ,
    completed_by          UUID,
    charge_posted_at      TIMESTAMPTZ,
    cancelled_at          TIMESTAMPTZ,
    cancelled_by          UUID,
    cancel_reason         VARCHAR(300),
    created_by            UUID          NOT NULL,
    created_at            TIMESTAMPTZ   NOT NULL DEFAULT now(),
    version               BIGINT        NOT NULL DEFAULT 0
);
CREATE UNIQUE INDEX ux_surgeries_number ON surgeries (hospital_id, surgery_number);
CREATE INDEX ix_surgeries_day ON surgeries (hospital_id, scheduled_date, ot_room_id);
CREATE INDEX ix_surgeries_patient ON surgeries (hospital_id, patient_id);
CREATE INDEX ix_surgeries_admission ON surgeries (admission_id);

-- WHO surgical safety checklist: one row per part (sign in, time out, sign out), recorded once.
CREATE TABLE surgery_checklists (
    id            UUID PRIMARY KEY,
    hospital_id   UUID         NOT NULL REFERENCES hospitals(id),
    surgery_id    UUID         NOT NULL REFERENCES surgeries(id),
    phase         VARCHAR(10)  NOT NULL CHECK (phase IN ('SIGN_IN', 'TIME_OUT', 'SIGN_OUT')),
    answers       TEXT         NOT NULL,
    remarks       VARCHAR(500),
    completed_by  UUID         NOT NULL,
    completed_at  TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX ux_surgery_checklists_phase ON surgery_checklists (surgery_id, phase);

CREATE TABLE operation_notes (
    id                    UUID PRIMARY KEY,
    hospital_id           UUID          NOT NULL REFERENCES hospitals(id),
    surgery_id            UUID          NOT NULL REFERENCES surgeries(id),
    status                VARCHAR(10)   NOT NULL DEFAULT 'DRAFT' CHECK (status IN ('DRAFT', 'SIGNED')),
    procedure_done        VARCHAR(300),
    incision              VARCHAR(200),
    findings              TEXT,
    steps                 TEXT,
    implants              VARCHAR(500),
    blood_loss_ml         INTEGER       CHECK (blood_loss_ml BETWEEN 0 AND 10000),
    drains                VARCHAR(200),
    specimens             VARCHAR(300),
    complications         VARCHAR(1000),
    post_op_instructions  TEXT,
    written_by            UUID          NOT NULL,
    signed_by             UUID,
    signed_at             TIMESTAMPTZ,
    amendment_count       INTEGER       NOT NULL DEFAULT 0,
    updated_at            TIMESTAMPTZ   NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX ux_operation_notes_surgery ON operation_notes (surgery_id);

-- ---------------------------------------------------------------- Maternity

CREATE TABLE pregnancies (
    id                 UUID PRIMARY KEY,
    hospital_id        UUID          NOT NULL REFERENCES hospitals(id),
    patient_id         UUID          NOT NULL REFERENCES patients(id),
    doctor_id          UUID          REFERENCES doctors(id),
    lmp                DATE          NOT NULL,
    edd_by_lmp         DATE          NOT NULL,
    edd_by_usg         DATE,
    usg_date           DATE,
    gravida            INTEGER       NOT NULL CHECK (gravida BETWEEN 1 AND 20),
    para               INTEGER       NOT NULL CHECK (para BETWEEN 0 AND 20),
    abortions          INTEGER       NOT NULL CHECK (abortions BETWEEN 0 AND 20),
    living             INTEGER       NOT NULL CHECK (living BETWEEN 0 AND 20),
    blood_group        VARCHAR(5),
    risk_factors       VARCHAR(1000),
    status             VARCHAR(10)   NOT NULL DEFAULT 'ONGOING' CHECK (status IN ('ONGOING', 'DELIVERED', 'ENDED')),
    end_reason         VARCHAR(300),
    created_by         UUID          NOT NULL,
    created_at         TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at         TIMESTAMPTZ,
    version            BIGINT        NOT NULL DEFAULT 0
);
-- One ongoing pregnancy per patient.
CREATE UNIQUE INDEX ux_pregnancies_ongoing ON pregnancies (hospital_id, patient_id) WHERE status = 'ONGOING';
CREATE INDEX ix_pregnancies_status ON pregnancies (hospital_id, status);

CREATE TABLE antenatal_visits (
    id                UUID PRIMARY KEY,
    hospital_id       UUID          NOT NULL REFERENCES hospitals(id),
    pregnancy_id      UUID          NOT NULL REFERENCES pregnancies(id),
    visit_date        DATE          NOT NULL,
    ga_days           INTEGER       NOT NULL,
    weight_kg         NUMERIC(5,1),
    bp_systolic       INTEGER,
    bp_diastolic      INTEGER,
    fundal_height_cm  INTEGER,
    fetal_heart_rate  INTEGER,
    haemoglobin       NUMERIC(4,1),
    urine_albumin     VARCHAR(10)   CHECK (urine_albumin IN ('NIL', 'TRACE', '1+', '2+', '3+', '4+')),
    urine_sugar       VARCHAR(10)   CHECK (urine_sugar IN ('NIL', 'TRACE', '1+', '2+', '3+', '4+')),
    oedema            BOOLEAN,
    presentation      VARCHAR(30),
    notes             VARCHAR(2000),
    next_visit_date   DATE,
    recorded_by       UUID          NOT NULL,
    created_at        TIMESTAMPTZ   NOT NULL DEFAULT now(),
    amendment_count   INTEGER       NOT NULL DEFAULT 0
);
CREATE INDEX ix_antenatal_visits_pregnancy ON antenatal_visits (pregnancy_id, visit_date);

CREATE TABLE deliveries (
    id                     UUID PRIMARY KEY,
    hospital_id            UUID          NOT NULL REFERENCES hospitals(id),
    patient_id             UUID          NOT NULL REFERENCES patients(id),
    admission_id           UUID          NOT NULL REFERENCES admissions(id),
    pregnancy_id           UUID          REFERENCES pregnancies(id),
    surgery_id             UUID          REFERENCES surgeries(id),
    labour_onset           VARCHAR(12)   NOT NULL CHECK (labour_onset IN ('SPONTANEOUS', 'INDUCED', 'NO_LABOUR')),
    labour_onset_at        TIMESTAMPTZ,
    delivered_at           TIMESTAMPTZ   NOT NULL,
    mode                   VARCHAR(12)   NOT NULL CHECK (mode IN ('NORMAL', 'VACUUM', 'FORCEPS', 'BREECH', 'LSCS')),
    lscs_indication        VARCHAR(300),
    ga_weeks               INTEGER,
    perineum               VARCHAR(20)   CHECK (perineum IN ('INTACT', 'EPISIOTOMY', 'TEAR_1', 'TEAR_2', 'TEAR_3', 'TEAR_4', 'NOT_APPLICABLE')),
    placenta               VARCHAR(100),
    blood_loss_ml          INTEGER       CHECK (blood_loss_ml BETWEEN 0 AND 10000),
    complications          VARCHAR(1000),
    mother_condition       VARCHAR(200),
    attendant_doctor_id    UUID          REFERENCES doctors(id),
    attendant_name         VARCHAR(150)  NOT NULL,
    attendant_type         VARCHAR(20)   NOT NULL CHECK (attendant_type IN ('DOCTOR', 'NURSE_MIDWIFE')),
    father_name            VARCHAR(150),
    permanent_address      VARCHAR(300),
    religion               VARCHAR(40),
    father_education       VARCHAR(60),
    mother_education       VARCHAR(60),
    father_occupation      VARCHAR(80),
    mother_occupation      VARCHAR(80),
    mother_age_at_marriage INTEGER       CHECK (mother_age_at_marriage BETWEEN 10 AND 60),
    informant_name         VARCHAR(150),
    recorded_by            UUID          NOT NULL,
    created_at             TIMESTAMPTZ   NOT NULL DEFAULT now(),
    amendment_count        INTEGER       NOT NULL DEFAULT 0
);
CREATE INDEX ix_deliveries_date ON deliveries (hospital_id, delivered_at);
CREATE UNIQUE INDEX ux_deliveries_pregnancy ON deliveries (pregnancy_id) WHERE pregnancy_id IS NOT NULL;
CREATE UNIQUE INDEX ux_deliveries_surgery ON deliveries (surgery_id) WHERE surgery_id IS NOT NULL;

CREATE TABLE newborns (
    id                 UUID PRIMARY KEY,
    hospital_id        UUID          NOT NULL REFERENCES hospitals(id),
    delivery_id        UUID          NOT NULL REFERENCES deliveries(id),
    birth_order        INTEGER       NOT NULL DEFAULT 1,
    register_number    VARCHAR(30)   NOT NULL,
    sex                VARCHAR(10)   NOT NULL CHECK (sex IN ('MALE', 'FEMALE', 'AMBIGUOUS')),
    weight_grams       INTEGER       NOT NULL CHECK (weight_grams BETWEEN 200 AND 7000),
    apgar_1            INTEGER       CHECK (apgar_1 BETWEEN 0 AND 10),
    apgar_5            INTEGER       CHECK (apgar_5 BETWEEN 0 AND 10),
    birth_status       VARCHAR(10)   NOT NULL CHECK (birth_status IN ('LIVE', 'STILLBIRTH')),
    resuscitation      VARCHAR(20)   NOT NULL DEFAULT 'NONE'
                       CHECK (resuscitation IN ('NONE', 'STIMULATION', 'SUCTION', 'BAG_MASK', 'INTUBATION', 'CPR')),
    notes              VARCHAR(500),
    baby_patient_id    UUID          REFERENCES patients(id),
    created_at         TIMESTAMPTZ   NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX ux_newborns_register ON newborns (hospital_id, register_number);
CREATE UNIQUE INDEX ux_newborns_baby ON newborns (baby_patient_id) WHERE baby_patient_id IS NOT NULL;
CREATE INDEX ix_newborns_delivery ON newborns (delivery_id, birth_order);

-- ---------------------------------------------------------------- ICU chart

-- One row per patient per clock hour, like a line on the paper flowsheet.
CREATE TABLE icu_hourly (
    id             UUID PRIMARY KEY,
    hospital_id    UUID          NOT NULL REFERENCES hospitals(id),
    admission_id   UUID          NOT NULL REFERENCES admissions(id),
    chart_hour     TIMESTAMPTZ   NOT NULL,
    heart_rate     INTEGER       CHECK (heart_rate BETWEEN 0 AND 300),
    bp_systolic    INTEGER       CHECK (bp_systolic BETWEEN 0 AND 300),
    bp_diastolic   INTEGER       CHECK (bp_diastolic BETWEEN 0 AND 200),
    spo2           INTEGER       CHECK (spo2 BETWEEN 0 AND 100),
    resp_rate      INTEGER       CHECK (resp_rate BETWEEN 0 AND 100),
    temperature_c  NUMERIC(4,1)  CHECK (temperature_c BETWEEN 25 AND 45),
    gcs            INTEGER       CHECK (gcs BETWEEN 3 AND 15),
    pain_score     INTEGER       CHECK (pain_score BETWEEN 0 AND 10),
    vent_mode      VARCHAR(20),
    fio2           INTEGER       CHECK (fio2 BETWEEN 21 AND 100),
    peep           NUMERIC(4,1)  CHECK (peep BETWEEN 0 AND 30),
    tidal_volume   INTEGER       CHECK (tidal_volume BETWEEN 0 AND 2000),
    set_rate       INTEGER       CHECK (set_rate BETWEEN 0 AND 80),
    note           VARCHAR(500),
    recorded_by    UUID          NOT NULL,
    updated_at     TIMESTAMPTZ   NOT NULL DEFAULT now(),
    amendment_count INTEGER      NOT NULL DEFAULT 0
);
CREATE UNIQUE INDEX ux_icu_hourly_hour ON icu_hourly (admission_id, chart_hour);

CREATE TABLE icu_infusions (
    id            UUID PRIMARY KEY,
    hospital_id   UUID          NOT NULL REFERENCES hospitals(id),
    admission_id  UUID          NOT NULL REFERENCES admissions(id),
    drug          VARCHAR(150)  NOT NULL,
    concentration VARCHAR(100),
    unit          VARCHAR(20)   NOT NULL CHECK (unit IN ('ml/hr', 'mcg/kg/min', 'mcg/min', 'mg/hr', 'units/hr', 'mg/kg/hr')),
    started_at    TIMESTAMPTZ   NOT NULL,
    started_by    UUID          NOT NULL,
    stopped_at    TIMESTAMPTZ,
    stopped_by    UUID
);
CREATE INDEX ix_icu_infusions_admission ON icu_infusions (admission_id, started_at);

CREATE TABLE icu_infusion_rates (
    id            UUID PRIMARY KEY,
    hospital_id   UUID          NOT NULL REFERENCES hospitals(id),
    infusion_id   UUID          NOT NULL REFERENCES icu_infusions(id),
    rate          NUMERIC(8,2)  NOT NULL CHECK (rate >= 0),
    from_at       TIMESTAMPTZ   NOT NULL,
    recorded_by   UUID          NOT NULL,
    created_at    TIMESTAMPTZ   NOT NULL DEFAULT now()
);
CREATE INDEX ix_icu_infusion_rates ON icu_infusion_rates (infusion_id, from_at);

-- Intake and output. Never edited: a wrong entry is struck out with a reason and stays visible.
CREATE TABLE icu_fluids (
    id            UUID PRIMARY KEY,
    hospital_id   UUID          NOT NULL REFERENCES hospitals(id),
    admission_id  UUID          NOT NULL REFERENCES admissions(id),
    recorded_at   TIMESTAMPTZ   NOT NULL,
    direction     VARCHAR(3)    NOT NULL CHECK (direction IN ('IN', 'OUT')),
    kind          VARCHAR(12)   NOT NULL CHECK (kind IN ('ORAL', 'IV', 'FEED', 'BLOOD', 'URINE', 'DRAIN', 'NG_ASPIRATE', 'VOMIT', 'STOOL')),
    volume_ml     INTEGER       NOT NULL CHECK (volume_ml BETWEEN 1 AND 5000),
    note          VARCHAR(200),
    recorded_by   UUID          NOT NULL,
    created_at    TIMESTAMPTZ   NOT NULL DEFAULT now(),
    voided_at     TIMESTAMPTZ,
    voided_by     UUID,
    void_reason   VARCHAR(300)
);
CREATE INDEX ix_icu_fluids_admission ON icu_fluids (admission_id, recorded_at);

-- ---------------------------------------------------------------- Nursing medication chart (MAR)

CREATE TABLE medication_orders (
    id             UUID PRIMARY KEY,
    hospital_id    UUID          NOT NULL REFERENCES hospitals(id),
    admission_id   UUID          NOT NULL REFERENCES admissions(id),
    medicine_id    UUID          REFERENCES medicines(id),
    medicine_name  VARCHAR(200)  NOT NULL,
    dose           VARCHAR(60)   NOT NULL,
    route          VARCHAR(10)   NOT NULL CHECK (route IN ('PO', 'IV', 'IM', 'SC', 'SL', 'PR', 'NEB', 'INH', 'TOP', 'NG')),
    frequency      VARCHAR(10)   NOT NULL CHECK (frequency IN ('OD', 'BD', 'TDS', 'QID', 'Q4H', 'Q6H', 'Q8H', 'Q12H', 'HS', 'STAT', 'SOS')),
    instructions   VARCHAR(300),
    start_at       TIMESTAMPTZ   NOT NULL,
    stop_at        TIMESTAMPTZ,
    ordered_by     UUID          NOT NULL,
    created_at     TIMESTAMPTZ   NOT NULL DEFAULT now(),
    stopped_at     TIMESTAMPTZ,
    stopped_by     UUID,
    stop_reason    VARCHAR(300)
);
CREATE INDEX ix_medication_orders_admission ON medication_orders (admission_id, start_at);

CREATE TABLE medication_administrations (
    id            UUID PRIMARY KEY,
    hospital_id   UUID          NOT NULL REFERENCES hospitals(id),
    order_id      UUID          NOT NULL REFERENCES medication_orders(id),
    scheduled_at  TIMESTAMPTZ,
    status        VARCHAR(10)   NOT NULL CHECK (status IN ('GIVEN', 'HELD', 'REFUSED')),
    given_at      TIMESTAMPTZ   NOT NULL,
    note          VARCHAR(300),
    recorded_by   UUID          NOT NULL,
    created_at    TIMESTAMPTZ   NOT NULL DEFAULT now()
);
-- Each scheduled dose is charted once.
CREATE UNIQUE INDEX ux_medication_administrations_dose ON medication_administrations (order_id, scheduled_at)
    WHERE scheduled_at IS NOT NULL;
CREATE INDEX ix_medication_administrations_order ON medication_administrations (order_id, given_at);
