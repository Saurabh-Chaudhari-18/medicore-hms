-- Security review fixes.

-- Sessions end when the password changes, the admin resets it, or the account is switched off or on:
-- every token carries the version it was issued with, and an older version is refused.
ALTER TABLE user_accounts ADD COLUMN session_version INT NOT NULL DEFAULT 0;
-- After an admin reset the staff member must choose their own password before using the app.
ALTER TABLE user_accounts ADD COLUMN must_change_password BOOLEAN NOT NULL DEFAULT FALSE;

-- Sessions ended by signing out, kept until the token would have expired anyway.
CREATE TABLE ended_sessions (
    token_id    UUID PRIMARY KEY,
    expires_at  TIMESTAMPTZ NOT NULL
);
CREATE INDEX ix_ended_sessions_expiry ON ended_sessions (expires_at);

-- The public booking page can be switched off per hospital.
ALTER TABLE hospitals ADD COLUMN online_booking_enabled BOOLEAN NOT NULL DEFAULT TRUE;
