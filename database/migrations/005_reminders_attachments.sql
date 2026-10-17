-- MV Garage 005: maintenance reminders and attachment metadata (PostgreSQL 15+).
-- File bytes live in object storage later, not in PostgreSQL or Git.
BEGIN;

CREATE TABLE service_reminders (
 id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
 vehicle_id uuid NOT NULL REFERENCES vehicles(id) ON DELETE RESTRICT,
 created_by_account_id uuid NOT NULL REFERENCES accounts(id) ON DELETE RESTRICT,
 title text NOT NULL CHECK (length(btrim(title)) > 0),
 description text,
 category text NOT NULL DEFAULT 'OTHER'
   CHECK (category IN ('OIL','FILTER','BRAKES','TIMING_BELT','INSPECTION','INSURANCE','TIRES','OTHER')),
 status text NOT NULL DEFAULT 'ACTIVE'
   CHECK (status IN ('ACTIVE','PAUSED','COMPLETED','CANCELLED')),
 due_at timestamptz,
 due_odometer_km numeric(12,1) CHECK (due_odometer_km >= 0),
 repeat_interval_months integer CHECK (repeat_interval_months > 0),
 repeat_interval_km numeric(12,1) CHECK (repeat_interval_km > 0),
 remind_days_before integer NOT NULL DEFAULT 7 CHECK (remind_days_before BETWEEN 0 AND 365),
 remind_km_before numeric(12,1) NOT NULL DEFAULT 500 CHECK (remind_km_before >= 0),
 completed_at timestamptz,
 completed_odometer_km numeric(12,1) CHECK (completed_odometer_km >= 0),
 created_at timestamptz NOT NULL DEFAULT now(),
 updated_at timestamptz NOT NULL DEFAULT now(),
 deleted_at timestamptz,
 version bigint NOT NULL DEFAULT 1 CHECK (version > 0),
 CHECK (due_at IS NOT NULL OR due_odometer_km IS NOT NULL),
 CHECK ((status = 'COMPLETED') = (completed_at IS NOT NULL)),
 CHECK (completed_odometer_km IS NULL OR completed_at IS NOT NULL)
);
CREATE INDEX service_reminders_vehicle_status_idx
 ON service_reminders(vehicle_id,status) WHERE deleted_at IS NULL;
CREATE INDEX service_reminders_due_at_idx
 ON service_reminders(due_at) WHERE status='ACTIVE' AND deleted_at IS NULL;
CREATE INDEX service_reminders_due_km_idx
 ON service_reminders(vehicle_id,due_odometer_km)
 WHERE status='ACTIVE' AND due_odometer_km IS NOT NULL AND deleted_at IS NULL;

-- Tracks each notification attempt. Deduplication key allows retries without duplicates.
-- This table is for future server push; Android local WorkManager scheduling remains separate.
CREATE TABLE reminder_notifications (
 id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
 reminder_id uuid NOT NULL REFERENCES service_reminders(id) ON DELETE RESTRICT,
 recipient_account_id uuid NOT NULL REFERENCES accounts(id) ON DELETE RESTRICT,
 channel text NOT NULL CHECK (channel IN ('PUSH','EMAIL','IN_APP')),
 deduplication_key text NOT NULL CHECK(length(btrim(deduplication_key)) > 0),
 delivery_status text NOT NULL DEFAULT 'PENDING'
   CHECK (delivery_status IN ('PENDING','SENT','FAILED','CANCELLED')),
 scheduled_at timestamptz NOT NULL,
 sent_at timestamptz,
 created_at timestamptz NOT NULL DEFAULT now(),
 UNIQUE (reminder_id,recipient_account_id,channel,deduplication_key),
 CHECK (sent_at IS NULL OR delivery_status = 'SENT')
);
CREATE INDEX reminder_notifications_pending_idx
 ON reminder_notifications(scheduled_at) WHERE delivery_status='PENDING';

CREATE TABLE attachments (
 id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
 vehicle_id uuid NOT NULL REFERENCES vehicles(id) ON DELETE RESTRICT,
 uploaded_by_account_id uuid NOT NULL REFERENCES accounts(id) ON DELETE RESTRICT,
 storage_key text NOT NULL UNIQUE CHECK(length(btrim(storage_key)) > 0),
 original_file_name text NOT NULL CHECK(length(btrim(original_file_name)) > 0),
 mime_type text NOT NULL CHECK(length(btrim(mime_type)) > 0),
 byte_size bigint NOT NULL CHECK(byte_size > 0),
 sha256_hex text CHECK (sha256_hex IS NULL OR sha256_hex ~ '^[0-9a-f]{64}$'),
 visibility text NOT NULL DEFAULT 'OWNER_ONLY'
   CHECK (visibility IN ('OWNER_ONLY','AUTHORIZED_DRIVERS')),
 upload_status text NOT NULL DEFAULT 'PENDING'
   CHECK (upload_status IN ('PENDING','AVAILABLE','FAILED')),
 created_at timestamptz NOT NULL DEFAULT now(),
 updated_at timestamptz NOT NULL DEFAULT now(),
 deleted_at timestamptz,
 version bigint NOT NULL DEFAULT 1 CHECK (version > 0),
 UNIQUE (id,vehicle_id)
);
CREATE INDEX attachments_vehicle_idx ON attachments(vehicle_id,created_at DESC)
 WHERE deleted_at IS NULL;

-- Explicit typed relations preserve foreign keys (no polymorphic parent_type/parent_id).
-- Composite FKs prohibit linking a document to a record from a different vehicle.
ALTER TABLE service_records ADD CONSTRAINT service_records_id_vehicle_uq UNIQUE (id,vehicle_id);
ALTER TABLE fuel_entries ADD CONSTRAINT fuel_entries_id_vehicle_uq UNIQUE (id,vehicle_id);
ALTER TABLE expenses ADD CONSTRAINT expenses_id_vehicle_uq UNIQUE (id,vehicle_id);
CREATE TABLE attachment_service_records (
 attachment_id uuid NOT NULL,
 service_record_id uuid NOT NULL,
 vehicle_id uuid NOT NULL,
 PRIMARY KEY (attachment_id,service_record_id),
 FOREIGN KEY (attachment_id,vehicle_id) REFERENCES attachments(id,vehicle_id) ON DELETE RESTRICT,
 FOREIGN KEY (service_record_id,vehicle_id) REFERENCES service_records(id,vehicle_id) ON DELETE RESTRICT
);
CREATE TABLE attachment_fuel_entries (
 attachment_id uuid NOT NULL,
 fuel_entry_id uuid NOT NULL,
 vehicle_id uuid NOT NULL,
 PRIMARY KEY (attachment_id,fuel_entry_id),
 FOREIGN KEY (attachment_id,vehicle_id) REFERENCES attachments(id,vehicle_id) ON DELETE RESTRICT,
 FOREIGN KEY (fuel_entry_id,vehicle_id) REFERENCES fuel_entries(id,vehicle_id) ON DELETE RESTRICT
);
CREATE TABLE attachment_expenses (
 attachment_id uuid NOT NULL,
 expense_id uuid NOT NULL,
 vehicle_id uuid NOT NULL,
 PRIMARY KEY (attachment_id,expense_id),
 FOREIGN KEY (attachment_id,vehicle_id) REFERENCES attachments(id,vehicle_id) ON DELETE RESTRICT,
 FOREIGN KEY (expense_id,vehicle_id) REFERENCES expenses(id,vehicle_id) ON DELETE RESTRICT
);

-- Actual file access must be through authorized API + short-lived signed URLs.
-- No direct client SQL access until server authentication and authorization exist.
COMMIT;
