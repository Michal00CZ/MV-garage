-- Apply ONCE, manually, after 008. Do not deploy backend OTP code before this.
BEGIN;
ALTER TABLE auth_email_challenges
  ADD COLUMN code_hmac text CHECK(code_hmac ~ '^[0-9a-f]{64}$'),
  ADD COLUMN failed_attempts integer NOT NULL DEFAULT 0
    CHECK(failed_attempts BETWEEN 0 AND 5);
CREATE INDEX auth_email_challenges_active_code_idx
  ON auth_email_challenges(account_id,created_at DESC)
  WHERE code_hmac IS NOT NULL AND consumed_at IS NULL;
COMMIT;
