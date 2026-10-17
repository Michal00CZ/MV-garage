-- MV Garage 004: unified service notebook; PostgreSQL 15+
-- Future MV Garage Office publishes immutable service records from completed jobs.
BEGIN;

CREATE TABLE service_records (
 id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
 vehicle_id uuid NOT NULL REFERENCES vehicles(id) ON DELETE RESTRICT,
 created_by_account_id uuid REFERENCES accounts(id) ON DELETE RESTRICT,
 source_type text NOT NULL CHECK (source_type IN ('OWNER','DRIVER','WORKSHOP')),
 verification_status text NOT NULL DEFAULT 'UNVERIFIED'
   CHECK (verification_status IN ('UNVERIFIED','WORKSHOP_CONFIRMED','REVOKED')),
 -- Office identifiers: nullable until Office module exists; backend will validate references.
 source_workshop_id uuid,
 source_work_order_id uuid,
 workshop_name text,
 performed_at timestamptz NOT NULL,
 odometer_km numeric(12,1) CHECK (odometer_km >= 0),
 title text NOT NULL CHECK(length(btrim(title)) > 0),
 description text,
 total_cost numeric(16,2) CHECK(total_cost >= 0),
 currency_code text NOT NULL DEFAULT 'CZK' CHECK(currency_code ~ '^[A-Z]{3}$'),
 created_at timestamptz NOT NULL DEFAULT now(),
 updated_at timestamptz NOT NULL DEFAULT now(),
 deleted_at timestamptz,
 version bigint NOT NULL DEFAULT 1 CHECK(version > 0),
 CHECK (
   (source_type = 'WORKSHOP' AND source_workshop_id IS NOT NULL
       AND source_work_order_id IS NOT NULL AND created_by_account_id IS NULL
       AND verification_status IN ('WORKSHOP_CONFIRMED','REVOKED'))
   OR
   (source_type IN ('OWNER','DRIVER') AND source_workshop_id IS NULL
       AND source_work_order_id IS NULL AND created_by_account_id IS NOT NULL
       AND verification_status = 'UNVERIFIED')
 )
);
CREATE UNIQUE INDEX service_records_office_order_unique
 ON service_records(source_workshop_id,source_work_order_id)
 WHERE source_type='WORKSHOP';
CREATE INDEX service_records_vehicle_date_idx
 ON service_records(vehicle_id,performed_at DESC) WHERE deleted_at IS NULL;

CREATE TABLE service_record_items (
 id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
 service_record_id uuid NOT NULL REFERENCES service_records(id) ON DELETE RESTRICT,
 kind text NOT NULL CHECK(kind IN ('LABOR','PART','OTHER')),
 name text NOT NULL CHECK(length(btrim(name)) > 0),
 quantity numeric(14,3) NOT NULL DEFAULT 1 CHECK(quantity > 0),
 unit text NOT NULL DEFAULT 'PCS',
 unit_price numeric(16,4) CHECK(unit_price >= 0),
 line_total numeric(16,2) CHECK(line_total >= 0),
 sort_order integer NOT NULL DEFAULT 0 CHECK(sort_order >= 0),
 created_at timestamptz NOT NULL DEFAULT now(),
 updated_at timestamptz NOT NULL DEFAULT now(),
 deleted_at timestamptz,
 version bigint NOT NULL DEFAULT 1 CHECK(version > 0)
);
CREATE INDEX service_record_items_parent_idx ON service_record_items(service_record_id,sort_order)
 WHERE deleted_at IS NULL;

-- Personal annotations are separate from workshop-attested details.
CREATE TABLE service_record_notes (
 id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
 service_record_id uuid NOT NULL REFERENCES service_records(id) ON DELETE RESTRICT,
 author_account_id uuid NOT NULL REFERENCES accounts(id) ON DELETE RESTRICT,
 note text NOT NULL CHECK(length(btrim(note)) > 0),
 created_at timestamptz NOT NULL DEFAULT now(),
 updated_at timestamptz NOT NULL DEFAULT now(),
 deleted_at timestamptz
);
CREATE INDEX service_record_notes_parent_idx ON service_record_notes(service_record_id);

-- DB prohibits changing original workshop-attested payload even before API exists.
-- Future Office corrections should append superseding revisions/events, NOT UPDATE this row.
CREATE OR REPLACE FUNCTION prevent_workshop_service_mutation()
RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE rec service_records%ROWTYPE;
BEGIN
 IF TG_TABLE_NAME = 'service_records' THEN
   IF OLD.source_type = 'WORKSHOP' THEN
     RAISE EXCEPTION 'Confirmed workshop service records are immutable';
   END IF;
 ELSIF TG_TABLE_NAME = 'service_record_items' THEN
   SELECT * INTO rec FROM service_records WHERE id=OLD.service_record_id;
   IF rec.source_type='WORKSHOP' THEN
     RAISE EXCEPTION 'Items of confirmed workshop service records are immutable';
   END IF;
 END IF;
 RETURN COALESCE(NEW,OLD);
END; $$;
CREATE TRIGGER guard_workshop_record
 BEFORE UPDATE OR DELETE ON service_records
 FOR EACH ROW EXECUTE FUNCTION prevent_workshop_service_mutation();
CREATE TRIGGER guard_workshop_item
 BEFORE UPDATE OR DELETE ON service_record_items
 FOR EACH ROW EXECUTE FUNCTION prevent_workshop_service_mutation();

-- Do not allow new items to be appended by ordinary writers after confirmation.
-- Trusted Office ingestion must insert parent and all items in the same transaction,
-- before an explicit finalize operation; until such protocol exists, these records
-- MUST be ingested by a privileged backend process only.
-- Backend must authorize actors, active vehicles, subscription/driver permissions,
-- and ownership. These tables are not safe for direct mobile access.
COMMIT;
