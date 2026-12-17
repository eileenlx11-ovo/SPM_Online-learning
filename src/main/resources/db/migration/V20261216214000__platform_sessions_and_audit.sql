ALTER TABLE users ADD COLUMN session_version BIGINT NOT NULL DEFAULT 0;
CREATE INDEX idx_audit_action ON audit_logs (action, id);
