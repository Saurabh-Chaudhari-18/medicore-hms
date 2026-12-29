-- Stores: controlled-drug registers in the pharmacy, the OT and ward consumables store, and the
-- biomedical waste register. Every row carries hospital_id and every query is scoped by it.
-- Register entries (H1 sales, narcotic destructions and counts) are never edited; waste entries are corrected
-- by amendment, with the previous version kept in clinical_amendments.

-- ================================================================ Controlled drugs

-- Drugs and Cosmetics Rules schedule of each medicine. The pharmacist confirms each classification.
ALTER TABLE medicines ADD COLUMN schedule VARCHAR(10) NOT NULL DEFAULT 'NONE'
    CHECK (schedule IN ('NONE', 'H', 'H1', 'X', 'NARCOTIC'));
ALTER TABLE medicines ADD COLUMN schedule_confirmed BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE medicines ADD COLUMN schedule_set_by UUID;
ALTER TABLE medicines ADD COLUMN schedule_set_at TIMESTAMPTZ;

-- Who prescribed, kept on the sale as it was at the time of sale (the H1 register is built from these).
ALTER TABLE pharmacy_sales ADD COLUMN prescription_source VARCHAR(12)
    CHECK (prescription_source IN ('CONSULTATION', 'ADMISSION', 'OUTSIDE'));
ALTER TABLE pharmacy_sales ADD COLUMN prescriber_name VARCHAR(150);
ALTER TABLE pharmacy_sales ADD COLUMN prescriber_address VARCHAR(300);
ALTER TABLE pharmacy_sales ADD COLUMN prescriber_reg_no VARCHAR(50);
ALTER TABLE pharmacy_sales ADD COLUMN patient_address VARCHAR(300);
-- The medicine's schedule when it was sold, so a later change of classification does not rewrite the register.
ALTER TABLE pharmacy_sale_lines ADD COLUMN schedule VARCHAR(10) NOT NULL DEFAULT 'NONE'
    CHECK (schedule IN ('NONE', 'H', 'H1', 'X', 'NARCOTIC'));
CREATE INDEX ix_pharmacy_sale_lines_schedule ON pharmacy_sale_lines (hospital_id, schedule) WHERE schedule <> 'NONE';

-- Narcotic and Schedule X stock destroyed (expired, broken, spoilt), with two witnesses.
CREATE TABLE controlled_destructions (
    id                    UUID PRIMARY KEY,
    hospital_id           UUID          NOT NULL REFERENCES hospitals(id),
    medicine_id           UUID          NOT NULL REFERENCES medicines(id),
    batch_id              UUID          NOT NULL REFERENCES medicine_batches(id),
    quantity              INTEGER       NOT NULL CHECK (quantity BETWEEN 1 AND 100000),
    reason                VARCHAR(12)   NOT NULL CHECK (reason IN ('EXPIRED', 'DAMAGED', 'SPOILT', 'OTHER')),
    details               VARCHAR(300)  NOT NULL,
    witness1_name         VARCHAR(150)  NOT NULL,
    witness1_designation  VARCHAR(100)  NOT NULL,
    witness2_name         VARCHAR(150)  NOT NULL,
    witness2_designation  VARCHAR(100)  NOT NULL,
    destroyed_at          TIMESTAMPTZ   NOT NULL,
    recorded_by           UUID          NOT NULL,
    created_at            TIMESTAMPTZ   NOT NULL DEFAULT now(),
    CHECK (lower(witness1_name) <> lower(witness2_name))
);
CREATE INDEX ix_controlled_destructions_medicine ON controlled_destructions (hospital_id, medicine_id, destroyed_at);

-- Physical counts of narcotic and Schedule X stock against the book balance.
CREATE TABLE controlled_counts (
    id                UUID PRIMARY KEY,
    hospital_id       UUID          NOT NULL REFERENCES hospitals(id),
    medicine_id       UUID          NOT NULL REFERENCES medicines(id),
    counted_at        TIMESTAMPTZ   NOT NULL,
    book_balance      INTEGER       NOT NULL,
    counted_quantity  INTEGER       NOT NULL CHECK (counted_quantity BETWEEN 0 AND 1000000),
    difference        INTEGER       NOT NULL,
    note              VARCHAR(300),
    witness_name      VARCHAR(150),
    counted_by        UUID          NOT NULL,
    created_at        TIMESTAMPTZ   NOT NULL DEFAULT now(),
    CHECK (difference = counted_quantity - book_balance),
    CHECK (difference = 0 OR note IS NOT NULL)
);
CREATE INDEX ix_controlled_counts_medicine ON controlled_counts (hospital_id, medicine_id, counted_at);

-- Register entries are never changed or removed.
CREATE FUNCTION stores_refuse_register_change() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION 'Register entries are never changed or deleted (%).', TG_TABLE_NAME;
END;
$$ LANGUAGE plpgsql;
CREATE TRIGGER tr_controlled_destructions_locked BEFORE UPDATE OR DELETE ON controlled_destructions
    FOR EACH ROW EXECUTE FUNCTION stores_refuse_register_change();
CREATE TRIGGER tr_controlled_counts_locked BEFORE UPDATE OR DELETE ON controlled_counts
    FOR EACH ROW EXECUTE FUNCTION stores_refuse_register_change();

-- ================================================================ OT and ward consumables store

-- Consumables can go on the inpatient bill. The category list is extended, not replaced, so categories added by
-- other modules stay allowed.
DO $$
DECLARE
    def  TEXT;
    vals TEXT;
BEGIN
    SELECT pg_get_constraintdef(c.oid) INTO def FROM pg_constraint c
    WHERE c.conname = 'ipd_charges_category_check' AND c.conrelid = 'ipd_charges'::regclass;
    IF def IS NULL THEN
        RAISE EXCEPTION 'ipd_charges_category_check not found';
    END IF;
    IF position('''CONSUMABLES''' IN def) = 0 THEN
        SELECT string_agg(DISTINCT quote_literal(m[1]), ', ') INTO vals FROM regexp_matches(def, '''([A-Z_]+)''', 'g') AS m;
        EXECUTE 'ALTER TABLE ipd_charges DROP CONSTRAINT ipd_charges_category_check';
        EXECUTE 'ALTER TABLE ipd_charges ADD CONSTRAINT ipd_charges_category_check CHECK (category IN ('
            || vals || ', ''CONSUMABLES''))';
    END IF;
END $$;
-- One bill line per issued item, at most.
CREATE UNIQUE INDEX ux_ipd_charges_consumables_source ON ipd_charges (hospital_id, source_id) WHERE category = 'CONSUMABLES';

CREATE TABLE store_items (
    id             UUID PRIMARY KEY,
    hospital_id    UUID          NOT NULL REFERENCES hospitals(id),
    name           VARCHAR(150)  NOT NULL,
    category       VARCHAR(20)   NOT NULL CHECK (category IN ('GLOVES', 'SYRINGES', 'IV', 'SUTURES', 'CATHETERS',
                                     'DRESSINGS', 'MASKS_GOWNS', 'DRAPES', 'OTHER')),
    unit           VARCHAR(20)   NOT NULL,
    reorder_level  INTEGER       NOT NULL DEFAULT 0 CHECK (reorder_level BETWEEN 0 AND 100000),
    billable       BOOLEAN       NOT NULL DEFAULT FALSE,
    patient_price  NUMERIC(10,2) CHECK (patient_price >= 0),
    active         BOOLEAN       NOT NULL DEFAULT TRUE,
    created_at     TIMESTAMPTZ   NOT NULL DEFAULT now(),
    CHECK (NOT billable OR patient_price IS NOT NULL)
);
CREATE UNIQUE INDEX ux_store_items_name ON store_items (hospital_id, lower(name));

-- A batch as received on one supplier invoice.
CREATE TABLE store_batches (
    id                 UUID PRIMARY KEY,
    hospital_id        UUID          NOT NULL REFERENCES hospitals(id),
    item_id            UUID          NOT NULL REFERENCES store_items(id),
    batch_number       VARCHAR(40)   NOT NULL,
    expiry_date        DATE,
    quantity_received  INTEGER       NOT NULL CHECK (quantity_received > 0),
    unit_cost          NUMERIC(10,2) NOT NULL CHECK (unit_cost >= 0),
    supplier           VARCHAR(150)  NOT NULL,
    invoice_number     VARCHAR(50)   NOT NULL,
    invoice_date       DATE,
    received_by        UUID          NOT NULL,
    received_at        TIMESTAMPTZ   NOT NULL
);
CREATE INDEX ix_store_batches_item ON store_batches (hospital_id, item_id, expiry_date);

-- Where each batch is now: the main store, the theatre's store or a ward's cupboard.
CREATE TABLE store_stock (
    id           UUID PRIMARY KEY,
    hospital_id  UUID         NOT NULL REFERENCES hospitals(id),
    item_id      UUID         NOT NULL REFERENCES store_items(id),
    batch_id     UUID         NOT NULL REFERENCES store_batches(id),
    location     VARCHAR(5)   NOT NULL CHECK (location IN ('MAIN', 'OT', 'WARD')),
    ward_id      UUID         REFERENCES wards(id),
    quantity     INTEGER      NOT NULL CHECK (quantity >= 0),
    CHECK ((location = 'WARD') = (ward_id IS NOT NULL))
);
CREATE UNIQUE INDEX ux_store_stock_place ON store_stock (batch_id, location, COALESCE(ward_id, '00000000-0000-0000-0000-000000000000'::uuid));
CREATE INDEX ix_store_stock_item ON store_stock (hospital_id, item_id, location);

CREATE TABLE store_issues (
    id               UUID PRIMARY KEY,
    hospital_id      UUID          NOT NULL REFERENCES hospitals(id),
    issue_number     VARCHAR(30)   NOT NULL,
    kind             VARCHAR(10)   NOT NULL CHECK (kind IN ('TO_WARD', 'TO_OT', 'PATIENT', 'SURGERY', 'USE')),
    from_location    VARCHAR(5)    NOT NULL CHECK (from_location IN ('MAIN', 'OT', 'WARD')),
    from_ward_id     UUID          REFERENCES wards(id),
    to_ward_id       UUID          REFERENCES wards(id),
    admission_id     UUID          REFERENCES admissions(id),
    surgery_id       UUID          REFERENCES surgeries(id),
    patient_id       UUID          REFERENCES patients(id),
    note             VARCHAR(300),
    idempotency_key  VARCHAR(64)   NOT NULL,
    issued_by        UUID          NOT NULL,
    issued_at        TIMESTAMPTZ   NOT NULL,
    CHECK ((from_location = 'WARD') = (from_ward_id IS NOT NULL)),
    CHECK ((kind = 'TO_WARD') = (to_ward_id IS NOT NULL)),
    CHECK (kind <> 'PATIENT' OR admission_id IS NOT NULL),
    CHECK (kind <> 'SURGERY' OR surgery_id IS NOT NULL)
);
CREATE UNIQUE INDEX ux_store_issues_number ON store_issues (hospital_id, issue_number);
CREATE UNIQUE INDEX ux_store_issues_idempotency ON store_issues (hospital_id, idempotency_key);
CREATE INDEX ix_store_issues_date ON store_issues (hospital_id, issued_at);
CREATE INDEX ix_store_issues_admission ON store_issues (hospital_id, admission_id);

CREATE TABLE store_issue_lines (
    id                 UUID PRIMARY KEY,
    hospital_id        UUID          NOT NULL REFERENCES hospitals(id),
    issue_id           UUID          NOT NULL REFERENCES store_issues(id),
    item_id            UUID          NOT NULL REFERENCES store_items(id),
    item_name          VARCHAR(150)  NOT NULL,
    unit               VARCHAR(20)   NOT NULL,
    quantity           INTEGER       NOT NULL CHECK (quantity BETWEEN 1 AND 10000),
    returned_quantity  INTEGER       NOT NULL DEFAULT 0 CHECK (returned_quantity >= 0),
    billable           BOOLEAN       NOT NULL,
    unit_price         NUMERIC(10,2) NOT NULL DEFAULT 0 CHECK (unit_price >= 0),
    billed             BOOLEAN       NOT NULL DEFAULT FALSE,
    CHECK (returned_quantity <= quantity)
);
CREATE INDEX ix_store_issue_lines_issue ON store_issue_lines (issue_id);

-- Which batches each issued line came from (earliest expiry first).
CREATE TABLE store_issue_batches (
    id                 UUID PRIMARY KEY,
    hospital_id        UUID         NOT NULL REFERENCES hospitals(id),
    line_id            UUID         NOT NULL REFERENCES store_issue_lines(id),
    batch_id           UUID         NOT NULL REFERENCES store_batches(id),
    quantity           INTEGER      NOT NULL CHECK (quantity > 0),
    returned_quantity  INTEGER      NOT NULL DEFAULT 0 CHECK (returned_quantity >= 0),
    CHECK (returned_quantity <= quantity)
);
CREATE INDEX ix_store_issue_batches_line ON store_issue_batches (line_id);

CREATE TABLE store_returns (
    id               UUID PRIMARY KEY,
    hospital_id      UUID          NOT NULL REFERENCES hospitals(id),
    issue_id         UUID          NOT NULL REFERENCES store_issues(id),
    line_id          UUID          NOT NULL REFERENCES store_issue_lines(id),
    quantity         INTEGER       NOT NULL CHECK (quantity BETWEEN 1 AND 10000),
    reason           VARCHAR(300)  NOT NULL,
    credited_amount  NUMERIC(12,2) NOT NULL DEFAULT 0,
    returned_by      UUID          NOT NULL,
    returned_at      TIMESTAMPTZ   NOT NULL
);
CREATE INDEX ix_store_returns_issue ON store_returns (issue_id);

-- Every change to store stock, so each figure can be explained.
CREATE TABLE store_movements (
    id                UUID PRIMARY KEY,
    hospital_id       UUID          NOT NULL REFERENCES hospitals(id),
    item_id           UUID          NOT NULL REFERENCES store_items(id),
    batch_id          UUID          NOT NULL REFERENCES store_batches(id),
    location          VARCHAR(5)    NOT NULL CHECK (location IN ('MAIN', 'OT', 'WARD')),
    ward_id           UUID          REFERENCES wards(id),
    change            INTEGER       NOT NULL CHECK (change <> 0),
    kind              VARCHAR(12)   NOT NULL CHECK (kind IN ('RECEIPT', 'TRANSFER_OUT', 'TRANSFER_IN', 'ISSUE', 'RETURN')),
    reference_id      UUID,
    reference_number  VARCHAR(50),
    note              VARCHAR(300),
    created_by        UUID          NOT NULL,
    created_at        TIMESTAMPTZ   NOT NULL
);
CREATE INDEX ix_store_movements_item ON store_movements (hospital_id, item_id, created_at);

-- ================================================================ Biomedical waste (BMW Rules 2016)

CREATE TABLE bmw_settings (
    hospital_id                UUID PRIMARY KEY REFERENCES hospitals(id),
    authorisation_number       VARCHAR(60),
    authorisation_valid_until  DATE,
    cbwtf_name                 VARCHAR(150),
    cbwtf_address              VARCHAR(300),
    updated_by                 UUID,
    updated_at                 TIMESTAMPTZ
);

-- Waste weighed each day, by colour category, for the whole hospital or by ward / theatre.
CREATE TABLE bmw_entries (
    id               UUID PRIMARY KEY,
    hospital_id      UUID          NOT NULL REFERENCES hospitals(id),
    entry_date       DATE          NOT NULL,
    location         VARCHAR(8)    NOT NULL CHECK (location IN ('HOSPITAL', 'WARD', 'OT')),
    ward_id          UUID          REFERENCES wards(id),
    yellow_kg        NUMERIC(7,2)  NOT NULL DEFAULT 0 CHECK (yellow_kg BETWEEN 0 AND 1000),
    red_kg           NUMERIC(7,2)  NOT NULL DEFAULT 0 CHECK (red_kg BETWEEN 0 AND 1000),
    white_kg         NUMERIC(7,2)  NOT NULL DEFAULT 0 CHECK (white_kg BETWEEN 0 AND 1000),
    blue_kg          NUMERIC(7,2)  NOT NULL DEFAULT 0 CHECK (blue_kg BETWEEN 0 AND 1000),
    note             VARCHAR(300),
    recorded_by      UUID          NOT NULL,
    recorded_at      TIMESTAMPTZ   NOT NULL,
    amendment_count  INTEGER       NOT NULL DEFAULT 0,
    CHECK ((location = 'WARD') = (ward_id IS NOT NULL)),
    CHECK (yellow_kg + red_kg + white_kg + blue_kg > 0)
);
CREATE UNIQUE INDEX ux_bmw_entries_place ON bmw_entries (hospital_id, entry_date, location,
    COALESCE(ward_id, '00000000-0000-0000-0000-000000000000'::uuid));

-- Each collection by the common biomedical waste treatment facility (CBWTF).
CREATE TABLE bmw_handovers (
    id               UUID PRIMARY KEY,
    hospital_id      UUID          NOT NULL REFERENCES hospitals(id),
    handed_over_at   TIMESTAMPTZ   NOT NULL,
    operator_name    VARCHAR(150)  NOT NULL,
    vehicle_number   VARCHAR(20)   NOT NULL,
    manifest_number  VARCHAR(50)   NOT NULL,
    yellow_bags      INTEGER       NOT NULL DEFAULT 0 CHECK (yellow_bags BETWEEN 0 AND 500),
    yellow_kg        NUMERIC(7,2)  NOT NULL DEFAULT 0 CHECK (yellow_kg BETWEEN 0 AND 5000),
    red_bags         INTEGER       NOT NULL DEFAULT 0 CHECK (red_bags BETWEEN 0 AND 500),
    red_kg           NUMERIC(7,2)  NOT NULL DEFAULT 0 CHECK (red_kg BETWEEN 0 AND 5000),
    white_bags       INTEGER       NOT NULL DEFAULT 0 CHECK (white_bags BETWEEN 0 AND 500),
    white_kg         NUMERIC(7,2)  NOT NULL DEFAULT 0 CHECK (white_kg BETWEEN 0 AND 5000),
    blue_bags        INTEGER       NOT NULL DEFAULT 0 CHECK (blue_bags BETWEEN 0 AND 500),
    blue_kg          NUMERIC(7,2)  NOT NULL DEFAULT 0 CHECK (blue_kg BETWEEN 0 AND 5000),
    received_by      VARCHAR(150)  NOT NULL,
    note             VARCHAR(300),
    recorded_by      UUID          NOT NULL,
    recorded_at      TIMESTAMPTZ   NOT NULL,
    amendment_count  INTEGER       NOT NULL DEFAULT 0,
    CHECK (yellow_kg + red_kg + white_kg + blue_kg > 0)
);
CREATE UNIQUE INDEX ux_bmw_handovers_manifest ON bmw_handovers (hospital_id, lower(manifest_number));
CREATE INDEX ix_bmw_handovers_date ON bmw_handovers (hospital_id, handed_over_at);
