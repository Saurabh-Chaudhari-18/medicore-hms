-- Ward nursing: the ward vitals chart with NEWS2, intake and output per shift, nurse shift handover (SBAR),
-- diet orders for the kitchen, and the doctors' prescription favourites.
-- Same rules as before: every row carries hospital_id and every query is scoped by it. Clinical entries are never
-- edited silently or deleted: a correction keeps the version it replaced in clinical_amendments.

-- ---------------------------------------------------------------- Shift times (one row per hospital)

-- Morning, evening and night start times. The night shift runs to the next morning's start; the hospital day used
-- for the 24-hour intake and output balance starts with the morning shift.
CREATE TABLE ward_settings (
    hospital_id    UUID PRIMARY KEY REFERENCES hospitals(id),
    morning_start  TIME         NOT NULL DEFAULT '08:00',
    evening_start  TIME         NOT NULL DEFAULT '14:00',
    night_start    TIME         NOT NULL DEFAULT '20:00',
    updated_by     UUID,
    updated_at     TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CHECK (morning_start < evening_start AND evening_start < night_start)
);

-- ---------------------------------------------------------------- Ward vitals chart

-- The SpO2 scale for NEWS2. Scale 1 unless the doctor sets scale 2 (hypercapnic respiratory failure, target 88-92%).
-- The newest row for an admission applies; older rows are the history.
CREATE TABLE ward_spo2_scales (
    id            UUID PRIMARY KEY,
    hospital_id   UUID          NOT NULL REFERENCES hospitals(id),
    admission_id  UUID          NOT NULL REFERENCES admissions(id),
    scale         SMALLINT      NOT NULL CHECK (scale IN (1, 2)),
    reason        VARCHAR(300)  NOT NULL,
    set_by        UUID          NOT NULL,
    set_at        TIMESTAMPTZ   NOT NULL DEFAULT now()
);
CREATE INDEX ix_ward_spo2_scales_admission ON ward_spo2_scales (admission_id, set_at DESC);

-- One set of observations at the time it was taken. NEWS2 is worked out by the server and kept with the entry
-- (with the SpO2 scale that applied), so the ward lists can find medium and high scores.
CREATE TABLE ward_vitals (
    id               UUID PRIMARY KEY,
    hospital_id      UUID          NOT NULL REFERENCES hospitals(id),
    admission_id     UUID          NOT NULL REFERENCES admissions(id),
    taken_at         TIMESTAMPTZ   NOT NULL,
    temperature_c    NUMERIC(4,1)  CHECK (temperature_c BETWEEN 30 AND 43),
    pulse            INTEGER       CHECK (pulse BETWEEN 20 AND 250),
    bp_systolic      INTEGER       CHECK (bp_systolic BETWEEN 40 AND 300),
    bp_diastolic     INTEGER       CHECK (bp_diastolic BETWEEN 20 AND 200),
    resp_rate        INTEGER       CHECK (resp_rate BETWEEN 4 AND 70),
    spo2             INTEGER       CHECK (spo2 BETWEEN 50 AND 100),
    on_oxygen        BOOLEAN,
    oxygen_lpm       NUMERIC(4,1)  CHECK (oxygen_lpm BETWEEN 0.5 AND 60),
    consciousness    VARCHAR(12)   CHECK (consciousness IN ('ALERT', 'CONFUSION', 'VOICE', 'PAIN', 'UNRESPONSIVE')),
    pain_score       INTEGER       CHECK (pain_score BETWEEN 0 AND 10),
    blood_sugar      INTEGER       CHECK (blood_sugar BETWEEN 20 AND 600),
    weight_kg        NUMERIC(5,1)  CHECK (weight_kg BETWEEN 0.5 AND 250),
    note             VARCHAR(500),
    spo2_scale       SMALLINT      NOT NULL DEFAULT 1 CHECK (spo2_scale IN (1, 2)),
    news2_score      INTEGER,
    news2_complete   BOOLEAN       NOT NULL DEFAULT FALSE,
    news2_risk       VARCHAR(12)   CHECK (news2_risk IN ('LOW', 'LOW_MEDIUM', 'MEDIUM', 'HIGH')),
    entered_in_error BOOLEAN       NOT NULL DEFAULT FALSE,
    recorded_by      UUID          NOT NULL,
    created_at       TIMESTAMPTZ   NOT NULL DEFAULT now(),
    amendment_count  INTEGER       NOT NULL DEFAULT 0
);
CREATE INDEX ix_ward_vitals_admission ON ward_vitals (admission_id, taken_at DESC);
CREATE INDEX ix_ward_vitals_hospital ON ward_vitals (hospital_id, taken_at DESC);

-- Intake and output added up for one shift, as on the paper I/O chart. One row per patient per shift.
CREATE TABLE ward_fluid_shifts (
    id               UUID PRIMARY KEY,
    hospital_id      UUID          NOT NULL REFERENCES hospitals(id),
    admission_id     UUID          NOT NULL REFERENCES admissions(id),
    shift_date       DATE          NOT NULL,
    shift            VARCHAR(10)   NOT NULL CHECK (shift IN ('MORNING', 'EVENING', 'NIGHT')),
    oral_ml          INTEGER       CHECK (oral_ml BETWEEN 0 AND 10000),
    iv_ml            INTEGER       CHECK (iv_ml BETWEEN 0 AND 10000),
    other_in_ml      INTEGER       CHECK (other_in_ml BETWEEN 0 AND 10000),
    urine_ml         INTEGER       CHECK (urine_ml BETWEEN 0 AND 10000),
    drain_ml         INTEGER       CHECK (drain_ml BETWEEN 0 AND 10000),
    vomit_ml         INTEGER       CHECK (vomit_ml BETWEEN 0 AND 10000),
    other_out_ml     INTEGER       CHECK (other_out_ml BETWEEN 0 AND 10000),
    note             VARCHAR(300),
    recorded_by      UUID          NOT NULL,
    created_at       TIMESTAMPTZ   NOT NULL DEFAULT now(),
    amendment_count  INTEGER       NOT NULL DEFAULT 0
);
CREATE UNIQUE INDEX ux_ward_fluid_shifts ON ward_fluid_shifts (admission_id, shift_date, shift);

-- ---------------------------------------------------------------- Nurse shift handover

-- The outgoing nurse's SBAR note for one patient at the end of a shift; the incoming nurse marks it received.
CREATE TABLE ward_handovers (
    id               UUID PRIMARY KEY,
    hospital_id      UUID           NOT NULL REFERENCES hospitals(id),
    admission_id     UUID           NOT NULL REFERENCES admissions(id),
    ward_id          UUID           NOT NULL REFERENCES wards(id),
    bed_code         VARCHAR(20)    NOT NULL,
    shift_date       DATE           NOT NULL,
    shift            VARCHAR(10)    NOT NULL CHECK (shift IN ('MORNING', 'EVENING', 'NIGHT')),
    situation        VARCHAR(1000)  NOT NULL,
    background       VARCHAR(1000),
    assessment       VARCHAR(1000),
    recommendation   VARCHAR(1000),
    written_by       UUID           NOT NULL,
    written_at       TIMESTAMPTZ    NOT NULL DEFAULT now(),
    received_by      UUID,
    received_at      TIMESTAMPTZ,
    amendment_count  INTEGER        NOT NULL DEFAULT 0
);
CREATE UNIQUE INDEX ux_ward_handovers_shift ON ward_handovers (admission_id, shift_date, shift);
CREATE INDEX ix_ward_handovers_ward ON ward_handovers (hospital_id, ward_id, shift_date, shift);

-- Things the next shift must do for a patient (repeat sugar at 6 am, send urine culture). Ticked off, never deleted.
CREATE TABLE ward_tasks (
    id            UUID PRIMARY KEY,
    hospital_id   UUID          NOT NULL REFERENCES hospitals(id),
    admission_id  UUID          NOT NULL REFERENCES admissions(id),
    description   VARCHAR(300)  NOT NULL,
    due_at        TIMESTAMPTZ,
    created_by    UUID          NOT NULL,
    created_at    TIMESTAMPTZ   NOT NULL DEFAULT now(),
    done_by       UUID,
    done_at       TIMESTAMPTZ
);
CREATE INDEX ix_ward_tasks_admission ON ward_tasks (admission_id, created_at);

-- ---------------------------------------------------------------- Diet orders

-- The doctor's diet order. The newest one for an admission applies; older ones are the history.
CREATE TABLE diet_orders (
    id            UUID PRIMARY KEY,
    hospital_id   UUID          NOT NULL REFERENCES hospitals(id),
    admission_id  UUID          NOT NULL REFERENCES admissions(id),
    diet          VARCHAR(15)   NOT NULL CHECK (diet IN ('NORMAL', 'SOFT', 'LIQUID', 'CLEAR_LIQUID', 'DIABETIC', 'LOW_SALT',
                                                         'RENAL', 'HIGH_PROTEIN', 'NIL_BY_MOUTH', 'OTHER')),
    nbm_from      TIMESTAMPTZ,
    other_diet    VARCHAR(100),
    notes         VARCHAR(300),
    ordered_by    UUID          NOT NULL,
    ordered_at    TIMESTAMPTZ   NOT NULL DEFAULT now(),
    CHECK ((diet = 'NIL_BY_MOUTH') = (nbm_from IS NOT NULL)),
    CHECK (diet <> 'OTHER' OR other_diet IS NOT NULL)
);
CREATE INDEX ix_diet_orders_admission ON diet_orders (admission_id, ordered_at DESC);

-- ---------------------------------------------------------------- Prescription favourites

-- A doctor's saved prescription for a common condition. Private to the doctor unless shared with the hospital's
-- doctors. Only the owner changes it. Removing one hides it (archived_at); it is not a clinical record.
CREATE TABLE rx_favourites (
    id             UUID PRIMARY KEY,
    hospital_id    UUID           NOT NULL REFERENCES hospitals(id),
    owner_user_id  UUID           NOT NULL REFERENCES user_accounts(id),
    name           VARCHAR(100)   NOT NULL,
    diagnosis      VARCHAR(300),
    advice         VARCHAR(2000),
    shared         BOOLEAN        NOT NULL DEFAULT FALSE,
    use_count      INTEGER        NOT NULL DEFAULT 0,
    last_used_at   TIMESTAMPTZ,
    created_at     TIMESTAMPTZ    NOT NULL DEFAULT now(),
    updated_at     TIMESTAMPTZ    NOT NULL DEFAULT now(),
    archived_at    TIMESTAMPTZ
);
CREATE UNIQUE INDEX ux_rx_favourites_name ON rx_favourites (hospital_id, owner_user_id, lower(name)) WHERE archived_at IS NULL;
CREATE INDEX ix_rx_favourites_hospital ON rx_favourites (hospital_id, shared);

CREATE TABLE rx_favourite_items (
    id             UUID PRIMARY KEY,
    hospital_id    UUID          NOT NULL REFERENCES hospitals(id),
    favourite_id   UUID          NOT NULL REFERENCES rx_favourites(id),
    medicine_id    UUID          REFERENCES medicines(id),
    medicine_name  VARCHAR(200)  NOT NULL,
    dose           VARCHAR(50),
    frequency      VARCHAR(50),
    duration       VARCHAR(50),
    instructions   VARCHAR(200),
    sort_order     INTEGER       NOT NULL
);
CREATE INDEX ix_rx_favourite_items ON rx_favourite_items (favourite_id, sort_order);

CREATE TABLE rx_favourite_tests (
    hospital_id    UUID     NOT NULL REFERENCES hospitals(id),
    favourite_id   UUID     NOT NULL REFERENCES rx_favourites(id),
    lab_test_id    UUID     NOT NULL REFERENCES lab_tests(id),
    sort_order     INTEGER  NOT NULL,
    PRIMARY KEY (favourite_id, lab_test_id)
);
