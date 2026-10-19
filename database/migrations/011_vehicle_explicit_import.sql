BEGIN;
ALTER TABLE vehicles ADD COLUMN odometer_km bigint NOT NULL DEFAULT 0 CHECK (odometer_km >= 0);
ALTER TABLE vehicles ADD COLUMN engine text NOT NULL DEFAULT '';
ALTER TABLE vehicles ADD COLUMN fuel_type text NOT NULL DEFAULT '';
ALTER TABLE vehicles ADD COLUMN notes text NOT NULL DEFAULT '';
CREATE TABLE vehicle_local_origins (
 account_id uuid NOT NULL REFERENCES accounts(id) ON DELETE RESTRICT,
 local_id uuid NOT NULL,
 vehicle_id uuid NOT NULL REFERENCES vehicles(id) ON DELETE RESTRICT,
 created_at timestamptz NOT NULL DEFAULT now(),
 PRIMARY KEY (account_id,local_id),
 UNIQUE(vehicle_id)
);
COMMIT;
