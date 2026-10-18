-- MV Garage 007 — first-party email/password authentication and revocable sessions.
-- PostgreSQL 15+, apply after 001..006. API-only database role, never mobile SQL.
BEGIN;
CREATE TABLE account_password_credentials (
 account_id uuid PRIMARY KEY REFERENCES accounts(id) ON DELETE RESTRICT,
 password_hash text NOT NULL CHECK(length(password_hash)>30),
 password_updated_at timestamptz NOT NULL DEFAULT now()
);
CREATE TABLE account_sessions (
 id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
 account_id uuid NOT NULL REFERENCES accounts(id) ON DELETE RESTRICT,
 token_sha256 text NOT NULL UNIQUE CHECK(token_sha256 ~ '^[0-9a-f]{64}$'),
 created_at timestamptz NOT NULL DEFAULT now(),
 expires_at timestamptz NOT NULL,
 revoked_at timestamptz,
 CHECK(expires_at > created_at)
);
CREATE INDEX account_sessions_active_account_idx
 ON account_sessions(account_id,expires_at) WHERE revoked_at IS NULL;
COMMIT;
