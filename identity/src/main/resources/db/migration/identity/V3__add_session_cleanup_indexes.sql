CREATE INDEX ix_sessions_revoked_at ON sessions (revoked_at) WHERE revoked_at IS NOT NULL;

CREATE INDEX ix_sessions_last_used_at ON sessions (last_used_at) WHERE revoked_at IS NULL;

CREATE INDEX ix_refresh_tokens_expires_at ON refresh_tokens (expires_at);