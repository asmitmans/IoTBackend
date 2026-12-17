-- V24__drop_device_pending_flags.sql

ALTER TABLE device DROP COLUMN config_pending;
ALTER TABLE device DROP COLUMN command_pending;