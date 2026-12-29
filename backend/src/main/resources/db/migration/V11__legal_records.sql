-- Legal records: the medico-legal case (MLC) register, consent forms with versioned templates, the consent gate
-- for the operation theatre, and ABHA (Ayushman Bharat Health Account) numbers on the patient record.
-- Same rules as before: every row carries hospital_id and every query is scoped by it. A signed MLC and a signed
-- consent are never overwritten or deleted; the database refuses it as well as the application.

-- ---------------------------------------------------------------- ABHA

-- The 14-digit ABHA number, stored as digits only (shown as XX-XXXX-XXXX-XXXX), and the ABHA address
-- (name@abdm, or name@sbx in the ABDM sandbox). Entered by hand: nothing here talks to ABDM yet.
ALTER TABLE patients ADD COLUMN abha_number VARCHAR(14) CHECK (abha_number ~ '^[0-9]{14}$');
ALTER TABLE patients ADD COLUMN abha_address VARCHAR(60) CHECK (abha_address = lower(abha_address));
-- One person, one ABHA: the same number or address cannot sit on two patients of the hospital.
CREATE UNIQUE INDEX ux_patients_abha_number ON patients (hospital_id, abha_number) WHERE abha_number IS NOT NULL;
CREATE UNIQUE INDEX ux_patients_abha_address ON patients (hospital_id, abha_address) WHERE abha_address IS NOT NULL;

-- ---------------------------------------------------------------- MLC register

CREATE TABLE medico_legal_cases (
    id                    UUID PRIMARY KEY,
    hospital_id           UUID          NOT NULL REFERENCES hospitals(id),
    mlc_number            VARCHAR(30)   NOT NULL,
    patient_id            UUID          NOT NULL REFERENCES patients(id),
    appointment_id        UUID          REFERENCES appointments(id),
    admission_id          UUID          REFERENCES admissions(id),
    -- Registered with a placeholder name because nobody knew who the patient was.
    unknown_patient       BOOLEAN       NOT NULL DEFAULT FALSE,
    arrived_at            TIMESTAMPTZ   NOT NULL,
    brought_by            VARCHAR(20)   NOT NULL
                          CHECK (brought_by IN ('POLICE', 'RELATIVE', 'AMBULANCE_108', 'SELF', 'PASSER_BY', 'OTHER')),
    brought_by_name       VARCHAR(150),
    brought_by_phone      VARCHAR(15),
    case_type             VARCHAR(25)   NOT NULL
                          CHECK (case_type IN ('ROAD_ACCIDENT', 'ASSAULT', 'BURNS', 'POISONING', 'FALL', 'DOG_BITE',
                                               'SNAKE_BITE', 'SEXUAL_ASSAULT', 'UNKNOWN_UNCONSCIOUS', 'BROUGHT_DEAD',
                                               'HANGING', 'DROWNING', 'ELECTRIC_SHOCK', 'OTHER')),
    case_type_other       VARCHAR(150),
    incident_at           TIMESTAMPTZ,
    incident_place        VARCHAR(200),
    -- In the words of the patient or the person who brought them.
    history               VARCHAR(3000),
    -- General examination: consciousness, vitals, smell of alcohol, clothing, and so on.
    findings              VARCHAR(6000),
    -- The injuries one by one (site, size, nature, notes), as JSON.
    injuries              TEXT          NOT NULL DEFAULT '[]',
    examining_doctor_id   UUID          REFERENCES doctors(id),
    police_station        VARCHAR(150),
    intimation_mode       VARCHAR(10)   CHECK (intimation_mode IN ('PHONE', 'WRITTEN', 'IN_PERSON')),
    intimated_at          TIMESTAMPTZ,
    police_officer_name   VARCHAR(150),
    police_buckle_number  VARCHAR(30),
    outcome               VARCHAR(12)   CHECK (outcome IN ('ADMITTED', 'REFERRED', 'DISCHARGED', 'DIED', 'ABSCONDED')),
    outcome_at            TIMESTAMPTZ,
    outcome_note          VARCHAR(300),
    status                VARCHAR(8)    NOT NULL DEFAULT 'DRAFT' CHECK (status IN ('DRAFT', 'SIGNED')),
    signed_by             UUID,
    signed_at             TIMESTAMPTZ,
    amendment_count       INTEGER       NOT NULL DEFAULT 0,
    created_by            UUID          NOT NULL,
    created_at            TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_by            UUID,
    updated_at            TIMESTAMPTZ,
    CHECK (case_type <> 'OTHER' OR case_type_other IS NOT NULL),
    CHECK (status = 'DRAFT' OR (signed_by IS NOT NULL AND signed_at IS NOT NULL AND examining_doctor_id IS NOT NULL))
);
CREATE UNIQUE INDEX ux_mlc_number ON medico_legal_cases (hospital_id, mlc_number);
CREATE INDEX ix_mlc_arrived ON medico_legal_cases (hospital_id, arrived_at DESC);
CREATE INDEX ix_mlc_patient ON medico_legal_cases (hospital_id, patient_id);
CREATE INDEX ix_mlc_admission ON medico_legal_cases (admission_id);

-- A medico-legal record is never deleted, and a signed one changes only together with an amendment
-- (which keeps the whole previous version in clinical_amendments).
CREATE FUNCTION mlc_guard() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP = 'DELETE' THEN
        RAISE EXCEPTION 'A medico-legal record is never deleted';
    END IF;
    IF OLD.status = 'SIGNED' THEN
        IF NEW.status <> 'SIGNED' OR NEW.signed_by IS DISTINCT FROM OLD.signed_by OR NEW.signed_at IS DISTINCT FROM OLD.signed_at
           OR NEW.mlc_number <> OLD.mlc_number OR NEW.hospital_id <> OLD.hospital_id OR NEW.created_at <> OLD.created_at THEN
            RAISE EXCEPTION 'A signed medico-legal record keeps its number and signature';
        END IF;
        IF NEW.amendment_count <> OLD.amendment_count + 1 THEN
            RAISE EXCEPTION 'A signed medico-legal record changes only by an amendment';
        END IF;
    END IF;
    RETURN NEW;
END $$;
CREATE TRIGGER trg_mlc_guard BEFORE UPDATE OR DELETE ON medico_legal_cases FOR EACH ROW EXECUTE FUNCTION mlc_guard();

-- ---------------------------------------------------------------- consent forms

-- The hospital's consent wording, in English and Marathi. Editing makes a new version; old versions stay,
-- because every consent made keeps the text it was made with.
CREATE TABLE consent_templates (
    id            UUID PRIMARY KEY,
    hospital_id   UUID          NOT NULL REFERENCES hospitals(id),
    kind          VARCHAR(20)   NOT NULL
                  CHECK (kind IN ('GENERAL', 'SURGERY', 'ANAESTHESIA', 'HIGH_RISK', 'BLOOD_TRANSFUSION', 'DAMA', 'REFUSAL')),
    version       INTEGER       NOT NULL CHECK (version >= 1),
    title_en      VARCHAR(200)  NOT NULL,
    title_mr      VARCHAR(200)  NOT NULL,
    body_en       VARCHAR(20000) NOT NULL,
    body_mr       VARCHAR(20000) NOT NULL,
    change_note   VARCHAR(300),
    created_by    UUID,
    created_at    TIMESTAMPTZ   NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX ux_consent_templates_version ON consent_templates (hospital_id, kind, version);

CREATE FUNCTION consent_template_guard() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'A consent template version is never changed; save a new version instead';
END $$;
CREATE TRIGGER trg_consent_template_guard BEFORE UPDATE OR DELETE ON consent_templates
    FOR EACH ROW EXECUTE FUNCTION consent_template_guard();

CREATE TABLE patient_consents (
    id                   UUID PRIMARY KEY,
    hospital_id          UUID          NOT NULL REFERENCES hospitals(id),
    consent_number       VARCHAR(30)   NOT NULL,
    patient_id           UUID          NOT NULL REFERENCES patients(id),
    admission_id         UUID          REFERENCES admissions(id),
    surgery_id           UUID          REFERENCES surgeries(id),
    template_id          UUID          NOT NULL REFERENCES consent_templates(id),
    kind                 VARCHAR(20)   NOT NULL,
    template_version     INTEGER       NOT NULL,
    language             VARCHAR(5)    NOT NULL CHECK (language IN ('en', 'mr')),
    title                VARCHAR(200)  NOT NULL,
    -- The text exactly as printed: the template version of the day with the blanks filled in.
    body                 VARCHAR(30000) NOT NULL,
    fields               TEXT          NOT NULL,
    status               VARCHAR(10)   NOT NULL DEFAULT 'PREPARED' CHECK (status IN ('PREPARED', 'SIGNED', 'WITHDRAWN')),
    first_printed_at     TIMESTAMPTZ,
    print_count          INTEGER       NOT NULL DEFAULT 0,
    signer_name          VARCHAR(150),
    signer_relationship  VARCHAR(40),
    witness_user_id      UUID          REFERENCES user_accounts(id),
    witness_name         VARCHAR(200),
    interpreter_name     VARCHAR(150),
    signed_at            TIMESTAMPTZ,
    signed_recorded_by   UUID,
    signed_recorded_at   TIMESTAMPTZ,
    withdrawn_reason     VARCHAR(500),
    withdrawn_by         UUID,
    withdrawn_at         TIMESTAMPTZ,
    created_by           UUID          NOT NULL,
    created_at           TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at           TIMESTAMPTZ,
    CHECK (status <> 'SIGNED' OR (signer_name IS NOT NULL AND witness_user_id IS NOT NULL AND signed_at IS NOT NULL)),
    CHECK (status <> 'WITHDRAWN' OR withdrawn_reason IS NOT NULL)
);
CREATE UNIQUE INDEX ux_patient_consents_number ON patient_consents (hospital_id, consent_number);
CREATE INDEX ix_patient_consents_patient ON patient_consents (hospital_id, patient_id, created_at DESC);
CREATE INDEX ix_patient_consents_admission ON patient_consents (admission_id);
CREATE INDEX ix_patient_consents_surgery ON patient_consents (surgery_id);

-- A consent is never deleted. Once signed, its text and signatures are fixed: it can only be withdrawn
-- (with a reason) and printed again.
CREATE FUNCTION patient_consent_guard() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP = 'DELETE' THEN
        RAISE EXCEPTION 'A consent record is never deleted';
    END IF;
    IF OLD.status = 'WITHDRAWN' AND (NEW.status <> 'WITHDRAWN' OR NEW.withdrawn_reason IS DISTINCT FROM OLD.withdrawn_reason) THEN
        RAISE EXCEPTION 'A withdrawn consent stays withdrawn';
    END IF;
    IF OLD.status IN ('SIGNED', 'WITHDRAWN') AND (
           NEW.body <> OLD.body OR NEW.title <> OLD.title OR NEW.fields <> OLD.fields OR NEW.language <> OLD.language
           OR NEW.template_id <> OLD.template_id OR NEW.patient_id <> OLD.patient_id
           OR NEW.surgery_id IS DISTINCT FROM OLD.surgery_id OR NEW.admission_id IS DISTINCT FROM OLD.admission_id
           OR NEW.signer_name IS DISTINCT FROM OLD.signer_name OR NEW.signer_relationship IS DISTINCT FROM OLD.signer_relationship
           OR NEW.witness_user_id IS DISTINCT FROM OLD.witness_user_id OR NEW.interpreter_name IS DISTINCT FROM OLD.interpreter_name
           OR NEW.signed_at IS DISTINCT FROM OLD.signed_at) THEN
        RAISE EXCEPTION 'A signed consent is locked';
    END IF;
    RETURN NEW;
END $$;
CREATE TRIGGER trg_patient_consent_guard BEFORE UPDATE OR DELETE ON patient_consents
    FOR EACH ROW EXECUTE FUNCTION patient_consent_guard();

-- The operation theatre's consent gate: a surgery goes into theatre with a signed consent for the surgery and one
-- for anaesthesia, or on the operating surgeon's emergency override, kept here with the reason.
ALTER TABLE surgeries ADD COLUMN consent_override_reason VARCHAR(500);
ALTER TABLE surgeries ADD COLUMN consent_override_by UUID;
ALTER TABLE surgeries ADD COLUMN consent_override_at TIMESTAMPTZ;
