-- V25__create_device_enrollment.sql

CREATE TABLE device_enrollment (
    device_id   BIGINT       PRIMARY KEY REFERENCES device(id) ON DELETE CASCADE,
    account_id  BIGINT       NOT NULL REFERENCES account(id) ON DELETE CASCADE,
    name        VARCHAR(100),
    expires_at  TIMESTAMPTZ  NOT NULL
);

CREATE INDEX idx_device_enrollment_account_id ON device_enrollment(account_id);