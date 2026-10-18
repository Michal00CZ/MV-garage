-- MV Garage 006: commercial plans, devices and idempotent offline import foundations.
-- PostgreSQL 15+. Apply AFTER 001..005. Do not expose tables to mobile clients.
BEGIN;

-- Existing plan code check was introduced in 001; expand it without losing grants.
ALTER TABLE subscription_plans DROP CONSTRAINT IF EXISTS subscription_plans_code_check;
ALTER TABLE subscription_plans ADD CONSTRAINT subscription_plans_code_check
  CHECK (code IN ('FREE','PREMIUM','FLEET'));
INSERT INTO subscription_plans(code,display_name) VALUES ('FLEET','Fleet')
  ON CONFLICT (code) DO NOTHING;

-- Fleet vehicle quota is billing-owned. Unlimited drivers; only ACTIVE vehicles billed.
CREATE TABLE fleet_entitlements (
 account_id uuid PRIMARY KEY REFERENCES accounts(id) ON DELETE RESTRICT,
 paid_vehicle_limit integer NOT NULL CHECK (paid_vehicle_limit > 0),
 billing_status text NOT NULL DEFAULT 'ACTIVE'
   CHECK (billing_status IN ('ACTIVE','PAST_DUE','SUSPENDED')),
 updated_at timestamptz NOT NULL DEFAULT now()
);

-- A user account authenticated by the future identity provider, not by PostgreSQL client.
-- The unique subject identifies the account without storing passwords/tokens here.
CREATE TABLE account_auth_identities (
 provider text NOT NULL CHECK (provider IN ('EMAIL','GOOGLE','APPLE')),
 provider_subject text NOT NULL CHECK (length(btrim(provider_subject)) > 0),
 account_id uuid NOT NULL REFERENCES accounts(id) ON DELETE RESTRICT,
 created_at timestamptz NOT NULL DEFAULT now(),
 PRIMARY KEY(provider,provider_subject),
 UNIQUE(account_id,provider)
);
CREATE INDEX account_auth_identities_account_idx ON account_auth_identities(account_id);

-- Devices can be revoked independently. Device id is not an authentication credential.
CREATE TABLE sync_devices (
 id uuid PRIMARY KEY,
 account_id uuid NOT NULL REFERENCES accounts(id) ON DELETE RESTRICT,
 platform text NOT NULL CHECK(platform IN ('ANDROID','IOS')),
 device_label text,
 first_seen_at timestamptz NOT NULL DEFAULT now(),
 last_seen_at timestamptz NOT NULL DEFAULT now(),
 revoked_at timestamptz,
 UNIQUE(account_id,id)
);
CREATE INDEX sync_devices_account_active_idx ON sync_devices(account_id)
 WHERE revoked_at IS NULL;

-- Import batches belong to a verified account/device. They are idempotent and
-- finalized atomically by the backend after validation and collision checks.
CREATE TABLE local_import_batches (
 id uuid PRIMARY KEY,
 account_id uuid NOT NULL,
 device_id uuid NOT NULL,
 status text NOT NULL DEFAULT 'PENDING'
   CHECK(status IN ('PENDING','IMPORTING','COMPLETED','FAILED')),
 started_at timestamptz NOT NULL DEFAULT now(),
 completed_at timestamptz,
 failed_reason_code text,
 FOREIGN KEY(account_id,device_id) REFERENCES sync_devices(account_id,id),
 CHECK ((status='COMPLETED') = (completed_at IS NOT NULL))
);
CREATE INDEX local_import_batches_account_idx
 ON local_import_batches(account_id,started_at DESC);

-- Key mapping: do not assume local phone UUIDs are globally trustworthy.
-- One source record maps to one server record; clients cannot claim another
-- account's object. Backend validates all referenced server records.
CREATE TABLE local_import_id_map (
 account_id uuid NOT NULL REFERENCES accounts(id) ON DELETE RESTRICT,
 device_id uuid NOT NULL,
 entity_type text NOT NULL CHECK(entity_type IN
   ('VEHICLE','FUEL','ODOMETER','EXPENSE','SERVICE','REMINDER','ATTACHMENT')),
 local_id text NOT NULL CHECK(length(btrim(local_id)) BETWEEN 1 AND 128),
 server_id uuid NOT NULL,
 import_batch_id uuid NOT NULL REFERENCES local_import_batches(id) ON DELETE RESTRICT,
 created_at timestamptz NOT NULL DEFAULT now(),
 PRIMARY KEY(account_id,device_id,entity_type,local_id),
 FOREIGN KEY(account_id,device_id) REFERENCES sync_devices(account_id,id),
 UNIQUE(account_id,entity_type,server_id)
);
CREATE INDEX local_import_id_map_batch_idx ON local_import_id_map(import_batch_id);

-- Replayed requests with the same ID must not create duplicate records.
CREATE TABLE sync_mutations (
 account_id uuid NOT NULL REFERENCES accounts(id) ON DELETE RESTRICT,
 device_id uuid NOT NULL,
 mutation_id uuid NOT NULL,
 entity_type text NOT NULL,
 entity_id uuid NOT NULL,
 operation text NOT NULL CHECK(operation IN ('CREATE','UPDATE','DELETE')),
 status text NOT NULL CHECK(status IN ('APPLIED','REJECTED')),
 resulting_version bigint,
 rejection_code text,
 applied_at timestamptz NOT NULL DEFAULT now(),
 PRIMARY KEY(account_id,device_id,mutation_id),
 FOREIGN KEY(account_id,device_id) REFERENCES sync_devices(account_id,id),
 CHECK (status='APPLIED' OR rejection_code IS NOT NULL)
);
CREATE INDEX sync_mutations_entity_idx ON sync_mutations(entity_type,entity_id,applied_at);

-- Trusted backend checks the effective plan on each write. A Fleet grant
-- is valid only with an active paid quota. Premium is capped at 10 active
-- vehicles and 5 distinct participating accounts INCLUDING owner.
CREATE OR REPLACE VIEW account_effective_plan AS
SELECT a.id AS account_id,
 CASE
   WHEN EXISTS (
     SELECT 1 FROM account_plan_grants g
     JOIN fleet_entitlements f ON f.account_id=g.account_id
     WHERE g.account_id=a.id AND g.plan_code='FLEET'
       AND f.billing_status='ACTIVE'
       AND g.revoked_at IS NULL AND g.valid_from <= now()
       AND (g.valid_until IS NULL OR g.valid_until > now())
   ) THEN 'FLEET'
   WHEN EXISTS (
     SELECT 1 FROM account_plan_grants g
     WHERE g.account_id=a.id AND g.plan_code='PREMIUM'
       AND g.revoked_at IS NULL AND g.valid_from <= now()
       AND (g.valid_until IS NULL OR g.valid_until > now())
   ) THEN 'PREMIUM'
   ELSE 'FREE'
 END AS plan_code
FROM accounts a WHERE a.deleted_at IS NULL AND a.status='ACTIVE';

CREATE OR REPLACE VIEW vehicle_effective_state AS
SELECT v.id AS vehicle_id, v.owner_account_id, v.is_primary, v.lifecycle_status,
       p.plan_code,
       (v.deleted_at IS NULL AND v.lifecycle_status='ACTIVE' AND
        (p.plan_code IN ('PREMIUM','FLEET') OR v.is_primary)) AS owner_can_interact,
       (v.deleted_at IS NULL AND v.lifecycle_status='ACTIVE' AND
        p.plan_code IN ('PREMIUM','FLEET')) AS drivers_may_interact
FROM vehicles v JOIN account_effective_plan p ON p.account_id=v.owner_account_id;

-- Quotas: Premium 10 ACTIVE cars, 5 distinct users (owner + 4 distinct invited);
-- Fleet paid_vehicle_limit ACTIVE cars, unlimited distinct drivers.
-- Because concurrent invites/vehicle creation can race, future privileged API
-- MUST lock the owner's account row in one transaction and enforce limits
-- before writing, not merely check counts in the UI or from these views.
-- Free downgrade retains existing data and suspends all invited-driver access.
-- No automatic deletion; no implicit Fleet grant on failed payment.
COMMIT;
