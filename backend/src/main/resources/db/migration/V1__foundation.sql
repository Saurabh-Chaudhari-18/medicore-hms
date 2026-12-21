-- MediCore HMS foundation schema: hospitals (tenants), staff accounts, departments, audit log.
-- Every hospital-owned table carries hospital_id, and every query is scoped by it.

CREATE TABLE hospitals (
    id          UUID PRIMARY KEY,
    code        VARCHAR(10)  NOT NULL UNIQUE,
    name        VARCHAR(200) NOT NULL,
    city        VARCHAR(100),
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE TABLE user_accounts (
    id             UUID PRIMARY KEY,
    hospital_id    UUID         NOT NULL REFERENCES hospitals(id),
    email          VARCHAR(255) NOT NULL,
    password_hash  VARCHAR(100) NOT NULL,
    full_name      VARCHAR(200) NOT NULL,
    role           VARCHAR(20)  NOT NULL CHECK (role IN ('ADMIN', 'RECEPTIONIST', 'DOCTOR', 'CASHIER')),
    active         BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at     TIMESTAMPTZ  NOT NULL DEFAULT now()
);
-- Email is the login name, so it must be unique across the whole platform.
CREATE UNIQUE INDEX ux_user_accounts_email ON user_accounts (lower(email));
CREATE INDEX ix_user_accounts_hospital ON user_accounts (hospital_id);

CREATE TABLE departments (
    id           UUID PRIMARY KEY,
    hospital_id  UUID         NOT NULL REFERENCES hospitals(id),
    name         VARCHAR(100) NOT NULL,
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX ux_departments_hospital_name ON departments (hospital_id, lower(name));

CREATE TABLE audit_events (
    id           UUID PRIMARY KEY,
    hospital_id  UUID REFERENCES hospitals(id),
    user_id      UUID,
    action       VARCHAR(50)  NOT NULL,
    entity_type  VARCHAR(50),
    entity_id    UUID,
    detail       VARCHAR(500),
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX ix_audit_events_hospital_time ON audit_events (hospital_id, created_at DESC);
