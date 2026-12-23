-- Online appointment requests from the hospital's public booking page.
-- A request is kept apart from the patient register: nothing a member of the public types
-- creates a patient record or a UHID. Reception links the request to a patient when the
-- person arrives, and only then does it become an appointment with a token.

CREATE TABLE online_bookings (
    id              UUID PRIMARY KEY,
    hospital_id     UUID         NOT NULL REFERENCES hospitals(id),
    reference       VARCHAR(10)  NOT NULL,
    doctor_id       UUID         NOT NULL REFERENCES doctors(id),
    booking_date    DATE         NOT NULL,
    slot_time       TIME         NOT NULL,
    patient_name    VARCHAR(200) NOT NULL,
    phone           VARCHAR(15)  NOT NULL,
    age             INTEGER      NOT NULL CHECK (age BETWEEN 0 AND 120),
    gender          VARCHAR(10)  NOT NULL CHECK (gender IN ('MALE', 'FEMALE', 'OTHER')),
    reason          VARCHAR(300),
    language        VARCHAR(5)   NOT NULL DEFAULT 'en',
    status          VARCHAR(12)  NOT NULL CHECK (status IN ('BOOKED', 'ARRIVED', 'CANCELLED')),
    cancelled_by    VARCHAR(10)  CHECK (cancelled_by IN ('PATIENT', 'HOSPITAL')),
    cancel_reason   VARCHAR(300),
    patient_id      UUID         REFERENCES patients(id),
    appointment_id  UUID         REFERENCES appointments(id),
    handled_by      UUID,
    handled_at      TIMESTAMPTZ,
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE UNIQUE INDEX ux_online_bookings_reference ON online_bookings (hospital_id, reference);
CREATE INDEX ix_online_bookings_day ON online_bookings (hospital_id, booking_date, doctor_id, slot_time);
CREATE INDEX ix_online_bookings_phone ON online_bookings (hospital_id, phone);
-- One open request per mobile number, doctor and day.
CREATE UNIQUE INDEX ux_online_bookings_open ON online_bookings (hospital_id, phone, doctor_id, booking_date)
    WHERE status = 'BOOKED';
