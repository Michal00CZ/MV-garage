-- MV Garage / PostgreSQL 15+
-- 002 Vehicle ownership, primary vehicle, invitations and granular driver permissions.
BEGIN;

CREATE TABLE vehicles (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    owner_account_id uuid NOT NULL REFERENCES accounts(id) ON DELETE RESTRICT,
    name text NOT NULL CHECK (length(btrim(name)) > 0),
    make text, model text, model_year integer CHECK (model_year BETWEEN 1886 AND 2200),
    vin text, registration_plate text,
    is_primary boolean NOT NULL DEFAULT false,
    lifecycle_status text NOT NULL DEFAULT 'ACTIVE'
        CHECK (lifecycle_status IN ('ACTIVE', 'ARCHIVED')),
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    deleted_at timestamptz,
    version bigint NOT NULL DEFAULT 1 CHECK (version > 0),
    UNIQUE(owner_account_id, id),
    CHECK (vin IS NULL OR (length(vin) = 17 AND vin = upper(vin)))
);

-- At MOST one primary per owner. Creation of first primary vehicle and changes
-- are performed by trusted application logic in a transaction.
CREATE UNIQUE INDEX vehicles_one_primary_per_owner
    ON vehicles(owner_account_id) WHERE is_primary AND deleted_at IS NULL;
CREATE INDEX vehicles_owner_idx ON vehicles(owner_account_id, created_at);

CREATE TABLE permission_catalog (
    code text PRIMARY KEY,
    description text NOT NULL
);
INSERT INTO permission_catalog (code, description) VALUES
('FUEL_CREATE', 'Add a vehicle fuel entry'),
('FUEL_READ_OWN', 'Read own fuel entries'),
('FUEL_READ_ALL', 'Read all fuel entries of this vehicle'),
('FUEL_UPDATE_OWN', 'Edit own fuel entries'),
('FUEL_UPDATE_ALL', 'Edit any fuel entry'),
('FUEL_DELETE_OWN', 'Delete own fuel entries'),
('FUEL_DELETE_ALL', 'Delete any fuel entry'),
('ODOMETER_CREATE', 'Record odometer readings'),
('EXPENSE_READ', 'View expenses'),
('EXPENSE_CREATE', 'Create expenses'),
('SERVICE_READ', 'View service records'),
('SERVICE_CREATE', 'Add manual service records'),
('DOCUMENT_READ', 'View documents');

CREATE TABLE vehicle_access (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    vehicle_id uuid NOT NULL REFERENCES vehicles(id) ON DELETE RESTRICT,
    account_id uuid NOT NULL REFERENCES accounts(id) ON DELETE RESTRICT,
    status text NOT NULL DEFAULT 'ACTIVE'
        CHECK (status IN ('ACTIVE', 'REVOKED')),
    invited_by_account_id uuid NOT NULL REFERENCES accounts(id) ON DELETE RESTRICT,
    created_at timestamptz NOT NULL DEFAULT now(),
    revoked_at timestamptz,
    UNIQUE(vehicle_id, account_id),
    CHECK ((status = 'REVOKED') = (revoked_at IS NOT NULL))
);
-- Invitee cannot equal owner; enforce via trigger below, as owner is in vehicles.

CREATE OR REPLACE FUNCTION check_vehicle_access_not_owner()
RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
  IF EXISTS (SELECT 1 FROM vehicles v WHERE v.id = NEW.vehicle_id
             AND v.owner_account_id = NEW.account_id) THEN
    RAISE EXCEPTION 'Vehicle owner cannot also be an invited driver';
  END IF;
  RETURN NEW;
END;
$$;
CREATE TRIGGER vehicle_access_prevent_owner
BEFORE INSERT OR UPDATE OF vehicle_id, account_id ON vehicle_access
FOR EACH ROW EXECUTE FUNCTION check_vehicle_access_not_owner();

CREATE TABLE vehicle_access_permissions (
    vehicle_access_id uuid NOT NULL REFERENCES vehicle_access(id) ON DELETE CASCADE,
    permission_code text NOT NULL REFERENCES permission_catalog(code),
    PRIMARY KEY(vehicle_access_id, permission_code)
);

CREATE TABLE vehicle_invitations (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    vehicle_id uuid NOT NULL REFERENCES vehicles(id) ON DELETE RESTRICT,
    invited_email text NOT NULL,
    invited_by_account_id uuid NOT NULL REFERENCES accounts(id) ON DELETE RESTRICT,
    token_hash text NOT NULL UNIQUE, -- do not save/send plaintext token in database
    status text NOT NULL DEFAULT 'PENDING'
        CHECK (status IN ('PENDING', 'ACCEPTED', 'EXPIRED', 'REVOKED')),
    expires_at timestamptz NOT NULL,
    accepted_at timestamptz,
    created_at timestamptz NOT NULL DEFAULT now(),
    CHECK (length(btrim(invited_email)) > 3),
    CHECK (expires_at > created_at)
);
CREATE INDEX vehicle_invitations_vehicle_idx ON vehicle_invitations(vehicle_id);

-- Current plan is evaluated on SERVER time. If a Premium grant is valid,
-- all non-archived vehicles are usable by their owner and invited drivers.
-- Free: ONLY primary vehicle is usable by owner; ALL driver access is paused.
-- Locked vehicles remain visible as minimal cards through a separate filtered API.
CREATE VIEW account_effective_plan AS
SELECT a.id AS account_id,
       CASE WHEN EXISTS (
           SELECT 1 FROM account_plan_grants g
           WHERE g.account_id = a.id AND g.plan_code = 'PREMIUM'
             AND g.revoked_at IS NULL AND g.valid_from <= now()
             AND (g.valid_until IS NULL OR g.valid_until > now())
       ) THEN 'PREMIUM' ELSE 'FREE' END AS plan_code
FROM accounts a WHERE a.deleted_at IS NULL;

CREATE VIEW vehicle_effective_state AS
SELECT v.id AS vehicle_id, v.owner_account_id, v.is_primary, v.lifecycle_status,
       p.plan_code,
       (v.deleted_at IS NULL AND v.lifecycle_status = 'ACTIVE'
        AND (p.plan_code = 'PREMIUM' OR v.is_primary)) AS owner_can_interact,
       (v.deleted_at IS NULL AND v.lifecycle_status = 'ACTIVE'
        AND p.plan_code = 'PREMIUM') AS drivers_may_interact
FROM vehicles v
JOIN account_effective_plan p ON p.account_id = v.owner_account_id;

-- IMPORTANT: These views are NOT authorization boundaries. Apply authentication,
-- vehicle ownership, minimal locked-card projections and write permissions in
-- backend before exposing endpoints. The future API must recheck entitlements
-- on every operation, including offline queued edits.
COMMIT;