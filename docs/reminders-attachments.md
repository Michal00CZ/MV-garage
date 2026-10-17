# Reminders and attachments (005)

## Reminders
- Due by date, mileage or both; recurrence settings are stored, scheduling logic is not implemented.
- Android WorkManager will schedule offline notifications. Server notification queue is future work.
- Odometer triggers must be evaluated on new mileage observations; the phone cannot know the vehicle's mileage automatically.

## Attachments
- Only file metadata and opaque storage keys are in PostgreSQL. Actual bytes will reside in private object storage.
- Explicit junction tables and composite FKs prevent cross-vehicle attachment links.
- A vehicle-level file need not link to an expense, refueling or service record.
- Backend must validate file type, size, authorization, virus risks, and signed download permissions.
- Driver document access requires active Premium owner plus DOCUMENT_READ and attachment visibility AUTHORIZED_DRIVERS.

## Outstanding work
- No auth, RLS, API access checks, upload/download service, notification delivery or sync yet.
- Reminder recurrence generation, fuel-derived odometer evaluation, and secure owner-controlled sharing belong to app/backend logic.
- Offline Room and private Android file storage will power the school MVP.

## Run the migration and smoke test
```bash
psql -v ON_ERROR_STOP=1 -d mv_garage_dev -f database/migrations/005_reminders_attachments.sql
psql -v ON_ERROR_STOP=1 -d mv_garage_dev -f database/tests/005_reminders_attachments_smoke.sql
```
Run prior migrations 001-004 first, in their order, against a disposable database. Not yet executed on PostgreSQL in this delivery.