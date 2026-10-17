-- MV Garage 003: vehicle operations (PostgreSQL 15+)
-- Monetary amounts are stored as numeric values with ISO currency codes.
BEGIN;

CREATE TABLE odometer_readings (
 id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
 vehicle_id uuid NOT NULL REFERENCES vehicles(id) ON DELETE RESTRICT,
 created_by_account_id uuid NOT NULL REFERENCES accounts(id) ON DELETE RESTRICT,
 recorded_at timestamptz NOT NULL,
 odometer_km numeric(12,1) NOT NULL CHECK (odometer_km >= 0),
 note text,
 created_at timestamptz NOT NULL DEFAULT now(),
 updated_at timestamptz NOT NULL DEFAULT now(),
 deleted_at timestamptz,
 version bigint NOT NULL DEFAULT 1 CHECK(version > 0)
);
CREATE INDEX odometer_readings_vehicle_date_idx ON odometer_readings(vehicle_id, recorded_at DESC) WHERE deleted_at IS NULL;

CREATE TABLE fuel_entries (
 id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
 vehicle_id uuid NOT NULL REFERENCES vehicles(id) ON DELETE RESTRICT,
 created_by_account_id uuid NOT NULL REFERENCES accounts(id) ON DELETE RESTRICT,
 fueled_at timestamptz NOT NULL,
 odometer_km numeric(12,1) NOT NULL CHECK(odometer_km >= 0),
 fuel_type text NOT NULL CHECK (fuel_type IN ('PETROL','DIESEL','LPG','CNG','ELECTRICITY','OTHER')),
 quantity numeric(14,3) NOT NULL CHECK(quantity > 0),
 quantity_unit text NOT NULL DEFAULT 'L' CHECK(quantity_unit IN ('L','KG','KWH')),
 price_per_unit numeric(16,4) NOT NULL CHECK(price_per_unit >= 0),
 total_cost numeric(16,2) NOT NULL CHECK(total_cost >= 0),
 currency_code text NOT NULL DEFAULT 'CZK' CHECK(currency_code ~ '^[A-Z]{3}$'),
 is_full_tank boolean,
 station_name text,
 note text,
 created_at timestamptz NOT NULL DEFAULT now(),
 updated_at timestamptz NOT NULL DEFAULT now(),
 deleted_at timestamptz,
 version bigint NOT NULL DEFAULT 1 CHECK(version > 0),
 CHECK (
   (fuel_type IN ('PETROL','DIESEL','LPG') AND quantity_unit='L')
   OR (fuel_type='CNG' AND quantity_unit='KG')
   OR (fuel_type='ELECTRICITY' AND quantity_unit='KWH')
   OR fuel_type='OTHER'
 )
);
CREATE INDEX fuel_entries_vehicle_time_idx ON fuel_entries(vehicle_id, fueled_at DESC) WHERE deleted_at IS NULL;
CREATE INDEX fuel_entries_author_idx ON fuel_entries(vehicle_id, created_by_account_id) WHERE deleted_at IS NULL;

CREATE TABLE expense_categories (
 id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
 owner_account_id uuid REFERENCES accounts(id) ON DELETE RESTRICT,
 code text,
 name text NOT NULL CHECK(length(btrim(name)) > 0),
 created_at timestamptz NOT NULL DEFAULT now(),
 CHECK ((owner_account_id IS NULL AND code IS NOT NULL) OR owner_account_id IS NOT NULL)
);
CREATE UNIQUE INDEX expense_categories_builtin_unique ON expense_categories(code) WHERE owner_account_id IS NULL;
CREATE UNIQUE INDEX expense_categories_custom_unique ON expense_categories(owner_account_id,lower(name)) WHERE owner_account_id IS NOT NULL;
INSERT INTO expense_categories(code,name) VALUES
 ('INSURANCE','Insurance'),('PARKING','Parking'),('TOLL','Toll and vignette'),
 ('WASH','Washing'),('TIRE','Tires'),('ACCESSORIES','Accessories'),('OTHER','Other');

CREATE TABLE expenses (
 id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
 vehicle_id uuid NOT NULL REFERENCES vehicles(id) ON DELETE RESTRICT,
 created_by_account_id uuid NOT NULL REFERENCES accounts(id) ON DELETE RESTRICT,
 category_id uuid NOT NULL REFERENCES expense_categories(id) ON DELETE RESTRICT,
 incurred_at timestamptz NOT NULL,
 title text NOT NULL CHECK(length(btrim(title)) > 0),
 amount numeric(16,2) NOT NULL CHECK(amount >= 0),
 currency_code text NOT NULL DEFAULT 'CZK' CHECK(currency_code ~ '^[A-Z]{3}$'),
 odometer_km numeric(12,1) CHECK(odometer_km >= 0),
 note text,
 created_at timestamptz NOT NULL DEFAULT now(),
 updated_at timestamptz NOT NULL DEFAULT now(),
 deleted_at timestamptz,
 version bigint NOT NULL DEFAULT 1 CHECK(version > 0)
);
CREATE INDEX expenses_vehicle_date_idx ON expenses(vehicle_id, incurred_at DESC) WHERE deleted_at IS NULL;

-- Accounting: fuel and maintenance costs stay in their own ledgers. Generic
-- expenses must NOT duplicate them. Reporting will UNION source ledgers.
-- Authorisation: drivers use ONE vehicle-wide fuel ledger. FUEL_READ_OWN vs
-- FUEL_READ_ALL filtering is enforced in future backend, not by this schema.
-- Do not expose raw tables directly to mobile clients.
-- Consumption (L/100km) requires full-to-full intervals, handling partial fills.
-- Electric charging/CNG require different metrics and separate calculations.
COMMIT;
