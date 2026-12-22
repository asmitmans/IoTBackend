-- V26__move_claim_window_to_device_enrollment.sql

INSERT INTO device_enrollment (device_id, account_id, name, expires_at)
SELECT id, account_id, name, claim_expires_at
FROM device
WHERE status = 'PENDING' AND account_id IS NOT NULL AND claim_expires_at IS NOT NULL;

UPDATE device SET status = 'UNCLAIMED', account_id = NULL, name = NULL
WHERE status = 'PENDING';

ALTER TABLE device DROP COLUMN claim_expires_at;

ALTER TABLE device DROP CONSTRAINT device_status_check;
ALTER TABLE device ADD CONSTRAINT device_status_check CHECK (status IN ('UNCLAIMED', 'ACTIVE', 'INACTIVE'));