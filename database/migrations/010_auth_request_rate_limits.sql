-- Apply ONCE after 009 on each database, before deploying rate-limited backend.
BEGIN;
CREATE TABLE auth_request_rate_limits (
    bucket text NOT NULL,
    client_key text NOT NULL CHECK (client_key ~ '^[0-9a-f]{64}$'),
    window_started_at timestamptz NOT NULL DEFAULT now(),
    attempts integer NOT NULL DEFAULT 0 CHECK (attempts >= 0),
    PRIMARY KEY (bucket, client_key)
);
CREATE INDEX auth_request_rate_limits_expiry_idx
    ON auth_request_rate_limits(window_started_at);
COMMIT;
