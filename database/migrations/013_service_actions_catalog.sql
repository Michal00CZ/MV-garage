-- MV Garage 013: multi-action service events and owner-scoped catalog.
-- Apply after 012 to DEV, verify regression and backups before PROD.
BEGIN;

ALTER TABLE service_records ADD COLUMN IF NOT EXISTS place text NOT NULL DEFAULT '';

CREATE TABLE IF NOT EXISTS service_custom_actions (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  owner_account_id uuid NOT NULL REFERENCES accounts(id) ON DELETE RESTRICT,
  name text NOT NULL CHECK (length(btrim(name)) BETWEEN 1 AND 120),
  created_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (owner_account_id, name)
);
CREATE INDEX IF NOT EXISTS service_custom_actions_owner_idx
 ON service_custom_actions(owner_account_id);

CREATE TABLE IF NOT EXISTS service_record_actions (
  id uuid PRIMARY KEY,
  service_record_id uuid NOT NULL REFERENCES service_records(id) ON DELETE RESTRICT,
  catalog_name text NOT NULL CHECK (length(btrim(catalog_name)) BETWEEN 1 AND 120),
  final_price numeric(16,2) CHECK(final_price >= 0),
  manual_price boolean NOT NULL DEFAULT false,
  position integer NOT NULL CHECK(position >= 0),
  created_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE(service_record_id, position)
);
CREATE INDEX IF NOT EXISTS service_record_actions_parent_idx
 ON service_record_actions(service_record_id);

CREATE TABLE IF NOT EXISTS service_record_action_parts (
  id uuid PRIMARY KEY,
  action_id uuid NOT NULL REFERENCES service_record_actions(id) ON DELETE RESTRICT,
  label text NOT NULL CHECK (length(btrim(label)) BETWEEN 1 AND 200),
  quantity_label text NOT NULL DEFAULT '' CHECK(length(quantity_label) <= 100),
  price numeric(16,2) CHECK(price >= 0),
  position integer NOT NULL CHECK(position >= 0),
  UNIQUE(action_id,position)
);
CREATE INDEX IF NOT EXISTS service_record_action_parts_parent_idx
 ON service_record_action_parts(action_id);

-- Parent workshop-issued records are immutable; item rows belong to the same trust model.
CREATE OR REPLACE FUNCTION guard_workshop_service_action()
RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE is_workshop boolean;
BEGIN
  IF TG_TABLE_NAME = 'service_record_actions' THEN
    SELECT source_type='WORKSHOP' INTO is_workshop
      FROM service_records WHERE id=COALESCE(NEW.service_record_id, OLD.service_record_id);
  ELSE
    SELECT sr.source_type='WORKSHOP' INTO is_workshop
      FROM service_record_actions a
      JOIN service_records sr ON sr.id=a.service_record_id
     WHERE a.id=COALESCE(NEW.action_id, OLD.action_id);
  END IF;
  IF is_workshop THEN
    RAISE EXCEPTION 'Workshop service records cannot be changed by clients';
  END IF;
  RETURN COALESCE(NEW,OLD);
END; $$;

CREATE TRIGGER guard_service_actions_workshop
 BEFORE INSERT OR UPDATE OR DELETE ON service_record_actions
 FOR EACH ROW EXECUTE FUNCTION guard_workshop_service_action();
CREATE TRIGGER guard_service_parts_workshop
 BEFORE INSERT OR UPDATE OR DELETE ON service_record_action_parts
 FOR EACH ROW EXECUTE FUNCTION guard_workshop_service_action();

COMMIT;
