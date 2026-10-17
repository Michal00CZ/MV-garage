-- MV Garage / PostgreSQL 15+
-- 001 Foundation: identities and server-controlled feature grants.
-- Run with psql -v ON_ERROR_STOP=1 -f database/migrations/001_foundation.sql
BEGIN;

CREATE EXTENSION IF NOT EXISTS pgcrypto;

CREATE TABLE accounts (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    email text NOT NULL,
    display_name text,
    status text NOT NULL DEFAULT 'ACTIVE'
        CHECK (status IN ('ACTIVE', 'SUSPENDED', 'DELETED')),
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    deleted_at timestamptz,
    version bigint NOT NULL DEFAULT 1 CHECK (version > 0),
    CONSTRAINT accounts_email_not_blank CHECK (length(btrim(email)) > 3)
);

-- Email is an account contact/login identifier, NOT a password store.
-- Identity provider/password handling will be integrated later in backend.
CREATE UNIQUE INDEX accounts_email_lower_unique
    ON accounts (lower(btrim(email))) WHERE deleted_at IS NULL;

CREATE TABLE subscription_plans (
    code text PRIMARY KEY CHECK (code IN ('FREE', 'PREMIUM')),
    display_name text NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now()
);
INSERT INTO subscription_plans (code, display_name)
VALUES ('FREE', 'Free'), ('PREMIUM', 'Premium');

-- Entitlements are granted by trusted backend/admin ONLY, never directly by client.
-- No grant or expired grant means FREE. This is not a payment ledger.
CREATE TABLE account_plan_grants (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    account_id uuid NOT NULL REFERENCES accounts(id) ON DELETE RESTRICT,
    plan_code text NOT NULL REFERENCES subscription_plans(code),
    valid_from timestamptz NOT NULL DEFAULT now(),
    valid_until timestamptz,
    revoked_at timestamptz,
    created_at timestamptz NOT NULL DEFAULT now(),
    CHECK (valid_until IS NULL OR valid_until > valid_from)
);
CREATE INDEX account_plan_grants_lookup_idx
    ON account_plan_grants(account_id, plan_code, valid_from, valid_until)
    WHERE revoked_at IS NULL;

-- Future backend transactions should update updated_at/version on writes.
-- Do not mistake these columns for an already implemented sync protocol.
COMMIT;