-- Patients: the language they read and their agreement to WhatsApp messages; messages sent to them
-- through ordinary WhatsApp links (wa.me, pressed "send" by a staff member, no paid service) with a log
-- of every one; the message wording, editable per hospital; the reception follow-up desk; and the
-- owner's WhatsApp number for the daily summary.

-- Most patients at a rural Maharashtra hospital read Marathi, so that is the default.
ALTER TABLE patients ADD COLUMN preferred_language VARCHAR(5) NOT NULL DEFAULT 'mr'
    CHECK (preferred_language IN ('en', 'mr'));
-- Nobody gets a WhatsApp message until reception has asked them and ticked the box.
ALTER TABLE patients ADD COLUMN whatsapp_consent BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE patients ADD COLUMN whatsapp_consent_at TIMESTAMPTZ;
ALTER TABLE patients ADD COLUMN whatsapp_consent_by UUID;

-- Every message opened in WhatsApp: who, when, which kind, to which number, and the exact text.
CREATE TABLE whatsapp_messages (
    id            UUID PRIMARY KEY,
    hospital_id   UUID         NOT NULL REFERENCES hospitals(id),
    patient_id    UUID         REFERENCES patients(id),
    message_type  VARCHAR(30)  NOT NULL CHECK (message_type IN ('APPOINTMENT_CONFIRMATION', 'APPOINTMENT_REMINDER',
                      'PRESCRIPTION', 'LAB_REPORT_READY', 'OPD_RECEIPT', 'IPD_BILL', 'DISCHARGE', 'FOLLOW_UP_REMINDER',
                      'DAILY_SUMMARY')),
    reference_id  UUID,
    phone         VARCHAR(15)  NOT NULL,
    language      VARCHAR(5)   NOT NULL CHECK (language IN ('en', 'mr')),
    body          TEXT         NOT NULL,
    sent_by       UUID         NOT NULL REFERENCES user_accounts(id),
    sent_at       TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX ix_whatsapp_messages_patient ON whatsapp_messages (hospital_id, patient_id, sent_at DESC);
CREATE INDEX ix_whatsapp_messages_reference ON whatsapp_messages (hospital_id, reference_id);
CREATE INDEX ix_whatsapp_messages_time ON whatsapp_messages (hospital_id, sent_at DESC);

-- The hospital's own wording for a message. With no row here, the built-in wording is used.
CREATE TABLE whatsapp_templates (
    hospital_id   UUID          NOT NULL REFERENCES hospitals(id),
    message_type  VARCHAR(30)   NOT NULL,
    language      VARCHAR(5)    NOT NULL CHECK (language IN ('en', 'mr')),
    body          VARCHAR(2000) NOT NULL,
    updated_by    UUID,
    updated_at    TIMESTAMPTZ   NOT NULL DEFAULT now(),
    PRIMARY KEY (hospital_id, message_type, language)
);

CREATE TABLE messaging_settings (
    hospital_id       UUID PRIMARY KEY REFERENCES hospitals(id),
    hospital_name_mr  VARCHAR(200),
    owner_name        VARCHAR(150),
    owner_phone       VARCHAR(15),
    owner_language    VARCHAR(5)   NOT NULL DEFAULT 'en' CHECK (owner_language IN ('en', 'mr')),
    updated_by        UUID,
    updated_at        TIMESTAMPTZ
);

-- What reception did about one item on the follow-up desk. The newest mark counts; older ones stay as history.
CREATE TABLE desk_contacts (
    id            UUID PRIMARY KEY,
    hospital_id   UUID         NOT NULL REFERENCES hospitals(id),
    item_type     VARCHAR(20)  NOT NULL CHECK (item_type IN ('FOLLOW_UP', 'APPOINTMENT', 'ONLINE_BOOKING', 'LAB_REPORT')),
    reference_id  UUID         NOT NULL,
    outcome       VARCHAR(20)  NOT NULL CHECK (outcome IN ('CONTACTED', 'BOOKED', 'NOT_REACHABLE', 'COLLECTED')),
    note          VARCHAR(300),
    marked_by     UUID         NOT NULL REFERENCES user_accounts(id),
    marked_at     TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX ix_desk_contacts_reference ON desk_contacts (hospital_id, reference_id, marked_at DESC);
