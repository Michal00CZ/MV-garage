# Service notebook v0.1

Two origins appear in a unified vehicle timeline:

* OWNER/DRIVER: manual maintenance entry, unverified, editable by permitted actors.
* WORKSHOP: attested service entry linked to a future MV Garage Office workshop/job,
  published by a trusted backend and immutable for ordinary users.

Workshop details and individual labor/parts are held in `service_record_items`.
User personal commentary stays in `service_record_notes` and cannot alter source evidence.
One Office job currently maps to at most one published service record.
Office IDs are placeholders until workshop migrations add foreign keys and ingestion rules.

## Caveats / outstanding hardening

- A trigger blocks UPDATE/DELETE of WORKSHOP rows and existing items. It does NOT yet
  block INSERT of additional items under workshop records; this must be resolved
  before untrusted API access (for example via explicit DRAFT→PUBLISHED transition
  and protected publication RPC). Do not expose these tables directly.
- Client-supplied WORKSHOP rows must be rejected by the future API and SQL roles.
- Auth, row level permissions, workshop verification, source order FK, record revisions,
  sync, attachment linking and true cross-row totals checks are still future work.
- Server must lock records for nonprimary vehicles when account has Free. The vehicle
  state helper from 002 alone does not enforce it.
- A verified service record must not automatically grant workshop access to
  private ownership, costs or historical documents.

## Manual smoke test

```bash
psql -v ON_ERROR_STOP=1 -d mv_garage_dev -f database/migrations/004_service.sql
psql -v ON_ERROR_STOP=1 -d mv_garage_dev -f database/tests/004_service_smoke.sql
```

Tests are authored but not yet executed against a running PostgreSQL instance.
