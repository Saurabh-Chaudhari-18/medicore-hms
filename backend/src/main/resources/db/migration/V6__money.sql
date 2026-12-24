-- Money: who pays for an admission (self, government scheme, insurance, corporate), scheme packages,
-- claims with their timeline and documents, insurer payments on the IPD bill, GST on pharmacy bills,
-- the cashier's day-end closing. Every row carries hospital_id and every query is scoped by it.

-- ---------------------------------------------------------------- Payer on an admission

-- One row per admission that is not plain self pay. No row means self pay.
CREATE TABLE admission_payers (
    admission_id   UUID PRIMARY KEY REFERENCES admissions(id),
    hospital_id    UUID         NOT NULL REFERENCES hospitals(id),
    payer_type     VARCHAR(12)  NOT NULL CHECK (payer_type IN ('SELF', 'PMJAY', 'MJPJAY', 'INSURANCE', 'CORPORATE')),
    card_number    VARCHAR(40),          -- scheme card, policy number or employee ID
    insurer_name   VARCHAR(150),         -- insurance company, or the employer for corporate
    tpa_name       VARCHAR(150),
    contact_name   VARCHAR(150),         -- who follows up the claim (Arogyamitra, TPA desk, HR)
    contact_phone  VARCHAR(15),
    notes          VARCHAR(300),
    updated_by     UUID,
    updated_at     TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX ix_admission_payers_type ON admission_payers (hospital_id, payer_type);

-- ---------------------------------------------------------------- Packages

-- The hospital's own list of scheme and TPA packages. Demo rows are marked sample: they are not official rates.
CREATE TABLE scheme_packages (
    id           UUID PRIMARY KEY,
    hospital_id  UUID          NOT NULL REFERENCES hospitals(id),
    scheme       VARCHAR(12)   NOT NULL CHECK (scheme IN ('PMJAY', 'MJPJAY', 'INSURANCE', 'CORPORATE')),
    code         VARCHAR(20)   NOT NULL,
    name         VARCHAR(200)  NOT NULL,
    speciality   VARCHAR(100),
    amount       NUMERIC(12,2) NOT NULL CHECK (amount > 0),
    sample       BOOLEAN       NOT NULL DEFAULT FALSE,
    active       BOOLEAN       NOT NULL DEFAULT TRUE,
    created_at   TIMESTAMPTZ   NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX ux_scheme_packages_code ON scheme_packages (hospital_id, scheme, lower(code));

-- ---------------------------------------------------------------- Claims

CREATE TABLE claims (
    id                    UUID PRIMARY KEY,
    hospital_id           UUID          NOT NULL REFERENCES hospitals(id),
    claim_number          VARCHAR(30)   NOT NULL,
    admission_id          UUID          NOT NULL REFERENCES admissions(id),
    payer_type            VARCHAR(12)   NOT NULL CHECK (payer_type IN ('PMJAY', 'MJPJAY', 'INSURANCE', 'CORPORATE')),
    status                VARCHAR(20)   NOT NULL CHECK (status IN ('DRAFT', 'PREAUTH_SUBMITTED', 'PREAUTH_APPROVED',
                              'PREAUTH_REJECTED', 'CLAIM_SUBMITTED', 'APPROVED', 'PAID', 'REJECTED')),
    claimed_amount        NUMERIC(12,2) NOT NULL DEFAULT 0 CHECK (claimed_amount >= 0),
    preauth_reference     VARCHAR(60),
    preauth_amount        NUMERIC(12,2) CHECK (preauth_amount > 0),
    approved_amount       NUMERIC(12,2) CHECK (approved_amount > 0),
    deduction_amount      NUMERIC(12,2) CHECK (deduction_amount >= 0),
    deduction_reason      VARCHAR(500),
    paid_amount           NUMERIC(12,2) CHECK (paid_amount > 0),
    paid_on               DATE,
    payment_reference     VARCHAR(100),
    payment_id            UUID,
    rejection_reason      VARCHAR(500),
    preauth_submitted_at  TIMESTAMPTZ,
    claim_submitted_at    TIMESTAMPTZ,
    created_by            UUID,
    created_at            TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at            TIMESTAMPTZ   NOT NULL DEFAULT now(),
    version               BIGINT        NOT NULL DEFAULT 0,
    CHECK (approved_amount IS NULL OR approved_amount <= claimed_amount),
    CHECK (paid_amount IS NULL OR paid_amount <= approved_amount)
);
CREATE UNIQUE INDEX ux_claims_number ON claims (hospital_id, claim_number);
-- One live claim per admission; a rejected one stays as history and a new one may be opened.
CREATE UNIQUE INDEX ux_claims_live_admission ON claims (admission_id) WHERE status NOT IN ('REJECTED', 'PREAUTH_REJECTED');
CREATE INDEX ix_claims_status ON claims (hospital_id, status, payer_type);

CREATE TABLE claim_packages (
    id           UUID PRIMARY KEY,
    hospital_id  UUID          NOT NULL REFERENCES hospitals(id),
    claim_id     UUID          NOT NULL REFERENCES claims(id),
    package_id   UUID          REFERENCES scheme_packages(id),
    code         VARCHAR(20)   NOT NULL,
    name         VARCHAR(200)  NOT NULL,
    amount       NUMERIC(12,2) NOT NULL CHECK (amount > 0),
    sort_order   INTEGER       NOT NULL DEFAULT 0
);
CREATE INDEX ix_claim_packages_claim ON claim_packages (claim_id, sort_order);

-- Every change of status, with who and when. Never edited.
CREATE TABLE claim_events (
    id           UUID PRIMARY KEY,
    hospital_id  UUID          NOT NULL REFERENCES hospitals(id),
    claim_id     UUID          NOT NULL REFERENCES claims(id),
    from_status  VARCHAR(20),
    to_status    VARCHAR(20)   NOT NULL,
    amount       NUMERIC(12,2),
    note         VARCHAR(500),
    created_by   UUID,
    created_at   TIMESTAMPTZ   NOT NULL DEFAULT now()
);
CREATE INDEX ix_claim_events_claim ON claim_events (claim_id, created_at);

CREATE TABLE claim_documents (
    claim_id     UUID         NOT NULL REFERENCES claims(id),
    doc_key      VARCHAR(30)  NOT NULL CHECK (doc_key IN ('ID_CARD', 'SCHEME_CARD', 'DISCHARGE_SUMMARY', 'FINAL_BILL', 'INVESTIGATIONS')),
    hospital_id  UUID         NOT NULL REFERENCES hospitals(id),
    received     BOOLEAN      NOT NULL DEFAULT FALSE,
    updated_by   UUID,
    updated_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    PRIMARY KEY (claim_id, doc_key)
);

-- ---------------------------------------------------------------- Insurer and scheme money on the IPD bill

-- INSURER: a settlement from the scheme or insurer, received by bank transfer (NEFT/RTGS/cheque) and
-- recorded from the claim. Only an insurer settlement is by bank, and an insurer settlement is only by bank.
ALTER TABLE ipd_payments DROP CONSTRAINT IF EXISTS ipd_payments_kind_check;
ALTER TABLE ipd_payments ADD CONSTRAINT ipd_payments_kind_check CHECK (kind IN ('DEPOSIT', 'PAYMENT', 'REFUND', 'INSURER'));
ALTER TABLE ipd_payments DROP CONSTRAINT IF EXISTS ipd_payments_mode_check;
ALTER TABLE ipd_payments ADD CONSTRAINT ipd_payments_mode_check CHECK (mode IN ('CASH', 'UPI', 'CARD', 'BANK'));
ALTER TABLE ipd_payments ADD CONSTRAINT ipd_payments_insurer_by_bank CHECK ((kind = 'INSURER') = (mode = 'BANK'));
ALTER TABLE ipd_payments ADD COLUMN claim_id UUID REFERENCES claims(id);
CREATE INDEX ix_ipd_payments_received ON ipd_payments (hospital_id, received_at);

-- ---------------------------------------------------------------- GST on pharmacy bills

ALTER TABLE hospitals ADD COLUMN gstin VARCHAR(15);

ALTER TABLE medicines ADD COLUMN hsn_code VARCHAR(8);
ALTER TABLE medicines ADD COLUMN gst_rate NUMERIC(4,2) NOT NULL DEFAULT 5 CHECK (gst_rate IN (0, 5, 12, 18));
-- TRUE while the HSN code and rate are the demo's sample values, until someone at the hospital confirms them.
ALTER TABLE medicines ADD COLUMN gst_sample BOOLEAN NOT NULL DEFAULT FALSE;

-- Tax as it stood on the day of the sale. Medicines issued to an inpatient's bill carry the HSN and rate
-- but no separate tax figures: they are part of the treatment bill.
ALTER TABLE pharmacy_sale_lines ADD COLUMN hsn_code VARCHAR(8);
ALTER TABLE pharmacy_sale_lines ADD COLUMN gst_rate NUMERIC(4,2);
ALTER TABLE pharmacy_sale_lines ADD COLUMN taxable_value NUMERIC(12,2);
ALTER TABLE pharmacy_sale_lines ADD COLUMN cgst NUMERIC(12,2);
ALTER TABLE pharmacy_sale_lines ADD COLUMN sgst NUMERIC(12,2);

-- Sales made before this change: work the tax backwards from the price with the medicine's rate.
UPDATE pharmacy_sale_lines l SET hsn_code = m.hsn_code, gst_rate = m.gst_rate
FROM medicines m WHERE m.id = l.medicine_id;
UPDATE pharmacy_sale_lines l
SET cgst = round(l.amount * l.gst_rate / (100 + l.gst_rate) / 2, 2),
    sgst = round(l.amount * l.gst_rate / (100 + l.gst_rate) / 2, 2),
    taxable_value = l.amount - 2 * round(l.amount * l.gst_rate / (100 + l.gst_rate) / 2, 2)
FROM pharmacy_sales s WHERE s.id = l.sale_id AND NOT s.charged_to_admission;

CREATE INDEX ix_pharmacy_sales_created ON pharmacy_sales (hospital_id, created_at);

-- ---------------------------------------------------------------- Day-end cash closing

-- One closed day per staff member who takes money. Reopening keeps the row (status REOPENED) as history.
CREATE TABLE cash_day_closes (
    id                 UUID PRIMARY KEY,
    hospital_id        UUID          NOT NULL REFERENCES hospitals(id),
    user_id            UUID          NOT NULL REFERENCES user_accounts(id),
    business_date      DATE          NOT NULL,
    status             VARCHAR(10)   NOT NULL CHECK (status IN ('CLOSED', 'REOPENED')),
    opening_float      NUMERIC(12,2) NOT NULL CHECK (opening_float >= 0),
    cash_in            NUMERIC(12,2) NOT NULL,
    cash_out           NUMERIC(12,2) NOT NULL,
    upi_total          NUMERIC(12,2) NOT NULL,
    card_total         NUMERIC(12,2) NOT NULL,
    expected_cash      NUMERIC(12,2) NOT NULL,
    counted_cash       NUMERIC(12,2) NOT NULL CHECK (counted_cash >= 0),
    difference         NUMERIC(12,2) NOT NULL,
    difference_reason  VARCHAR(300),
    entries            INTEGER       NOT NULL DEFAULT 0,
    closed_by          UUID          NOT NULL,
    closed_at          TIMESTAMPTZ   NOT NULL DEFAULT now(),
    reopened_by        UUID,
    reopened_at        TIMESTAMPTZ,
    reopen_reason      VARCHAR(300),
    CHECK (difference = 0 OR difference_reason IS NOT NULL)
);
CREATE UNIQUE INDEX ux_cash_day_closes_closed ON cash_day_closes (hospital_id, user_id, business_date) WHERE status = 'CLOSED';
CREATE INDEX ix_cash_day_closes_date ON cash_day_closes (hospital_id, business_date);
