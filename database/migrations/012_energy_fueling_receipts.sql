-- MV Garage 012: energy sources, detailed refuels/charging and receipt bytes.
-- Additive only: preserve all existing vehicles and fuel entries.
BEGIN;

CREATE TABLE vehicle_energy_sources (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  vehicle_id uuid NOT NULL REFERENCES vehicles(id) ON DELETE RESTRICT,
  slot smallint NOT NULL CHECK (slot IN (1,2)),
  energy_type text NOT NULL CHECK (energy_type IN (
    'PETROL','DIESEL','LPG','CNG','ELECTRICITY','HYDROGEN','OTHER')),
  capacity_milli bigint NOT NULL CHECK (capacity_milli > 0),
  range_km bigint NOT NULL DEFAULT 0 CHECK (range_km >= 0),
  valid_from timestamptz NOT NULL DEFAULT now(),
  valid_until timestamptz,
  created_at timestamptz NOT NULL DEFAULT now(),
  CHECK (valid_until IS NULL OR valid_until >= valid_from),
  CHECK (energy_type <> 'ELECTRICITY' OR range_km > 0)
);
CREATE UNIQUE INDEX vehicle_energy_active_slot_idx
  ON vehicle_energy_sources(vehicle_id,slot) WHERE valid_until IS NULL;
CREATE INDEX vehicle_energy_history_idx
  ON vehicle_energy_sources(vehicle_id,valid_from DESC);

ALTER TABLE fuel_entries
  ADD COLUMN energy_source_id uuid REFERENCES vehicle_energy_sources(id) ON DELETE RESTRICT,
  ADD COLUMN energy_type text NOT NULL DEFAULT 'OTHER',
  ADD COLUMN fuel_grade text NOT NULL DEFAULT '',
  ADD COLUMN premium_fuel boolean NOT NULL DEFAULT false,
  ADD COLUMN fuel_brand text NOT NULL DEFAULT '',
  ADD COLUMN is_free boolean NOT NULL DEFAULT false,
  ADD COLUMN level_before smallint,
  ADD COLUMN level_after smallint,
  ADD COLUMN duration_minutes integer,
  ADD COLUMN place text NOT NULL DEFAULT '',
  ADD COLUMN payment_method text NOT NULL DEFAULT '',
  ADD COLUMN driver_account_id uuid REFERENCES accounts(id) ON DELETE RESTRICT;

ALTER TABLE fuel_entries
  ADD CONSTRAINT fuel_entry_level_before_valid CHECK (level_before IS NULL OR level_before BETWEEN 0 AND 100),
  ADD CONSTRAINT fuel_entry_level_after_valid CHECK (level_after IS NULL OR level_after BETWEEN 0 AND 100),
  ADD CONSTRAINT fuel_entry_level_order_valid CHECK (
      level_before IS NULL OR level_after IS NULL OR level_before <= level_after),
  ADD CONSTRAINT fuel_entry_duration_valid CHECK (duration_minutes IS NULL OR duration_minutes >= 0),
  ADD CONSTRAINT fuel_entry_energy_type_valid CHECK (energy_type IN (
      'PETROL','DIESEL','LPG','CNG','ELECTRICITY','HYDROGEN','OTHER')),
  ADD CONSTRAINT fuel_entry_free_cost_valid CHECK (NOT is_free OR (total_cost = 0 AND price_per_unit = 0));

CREATE TABLE fuel_receipts (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  fuel_entry_id uuid NOT NULL UNIQUE REFERENCES fuel_entries(id) ON DELETE RESTRICT,
  file_name text NOT NULL,
  mime_type text NOT NULL CHECK (mime_type IN ('image/jpeg','image/png','application/pdf')),
  content bytea NOT NULL CHECK (octet_length(content) BETWEEN 1 AND 5242880),
  created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX fuel_receipts_entry_idx ON fuel_receipts(fuel_entry_id);

COMMIT;
