-- MV Garage 008: email verification + persistent authentication throttling.
BEGIN;
ALTER TABLE account_password_credentials
 ADD COLUMN email_verified_at timestamptz;
CREATE TABLE auth_email_challenges (
 id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
 account_id uuid NOT NULL REFERENCES accounts(id) ON DELETE RESTRICT,
 token_sha256 text NOT NULL UNIQUE CHECK (token_sha256 ~ '^[0-9a-f]{64}$'),
 created_at timestamptz NOT NULL DEFAULT now(),
 expires_at timestamptz NOT NULL,
 consumed_at timestamptz,
 CHECK(expires_at > created_at)
);
CREATE INDEX auth_email_challenges_account_idx
 ON auth_email_challenges(account_id,expires_at) WHERE consumed_at IS NULL;
-- Token output is delivered through a separately configured mail provider.
-- For failed sign-ins, key is a SHA256 hash of normalized email; no raw email.
CREATE TABLE auth_login_throttle (
 email_sha256 text PRIMARY KEY CHECK(email_sha256 ~ '^[0-9a-f]{64}$'),
 window_started_at timestamptz NOT NULL DEFAULT now(),
 attempts integer NOT NULL DEFAULT 0 CHECK(attempts >= 0),
 locked_until timestamptz
);
COMMIT;
