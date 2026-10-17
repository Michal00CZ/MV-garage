# MV Garage – database foundation (draft v0.1)

First two PostgreSQL 15+ migrations for the planned self-hosted backend.
These files do **not** yet constitute the running Android school application.

## Apply on a disposable PostgreSQL database

```bash
createdb mv_garage_dev
psql -v ON_ERROR_STOP=1 -d mv_garage_dev -f database/migrations/001_foundation.sql
psql -v ON_ERROR_STOP=1 -d mv_garage_dev -f database/migrations/002_vehicles.sql
psql -v ON_ERROR_STOP=1 -d mv_garage_dev -f database/tests/001_002_smoke.sql
```

Requires a PostgreSQL user allowed to create the `pgcrypto` extension.
Use a dedicated development database; migration scripts are intended to run once.
Test script runs in a transaction and rolls back. Expected message:
`NOTICE: Smoke tests passed`.

## Version control

Keep migrations, application code, and documentation in Git. Do not commit environment secrets or actual user data.
Read `docs/architecture.md` before implementing API/client access.
