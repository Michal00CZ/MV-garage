# MV Garage — standard DEV deployment

## Standard release (without SQL migration)
Changes to `backend/` on `main` are synchronized by the existing server sync timer.
The existing deploy timer builds the backend container, checks Python compilation,
starts it, verifies `/health`, and attempts rollback to the previous image if
the health check fails. No SSH interaction is required.

## One-time installation of managed deploy scripts
On mv-docker-01 after repo sync and after ensuring the current migration approval
file exists and matches the manually tested database schema:

```bash
sudo bash /opt/mvserver/mv-garage/deploy/install.sh
sudo mv-garage-release status
sudo systemctl enable --now mv-garage-deploy.timer
```

Scripts are installed root-owned (not executed from the writable checkout).
Git reads run as mvadmin; Docker operations run as root. The installed script
does not dynamically re-load itself when repo code changes: run the installer
again for intentional deploy infrastructure upgrades.

## SQL change (manual / approval required)
Deployment stops when the hash of `database/migrations` differs from the
approved version. This is deliberate. Steps:

1. Review the SQL, make a restorable database backup and test restore.
2. Apply pending migrations **once**, in order, using the migration DB role.
3. Run related SQL regression tests and verify the target database/schema.
4. On the server run `sudo mv-garage-release approve-migrations` and type
   `APPLIED-AND-TESTED`; then `sudo mv-garage-release deploy`.
5. Never approve SQL merely to make a failing deployment go away.

This approval is an **operator attestation**, not proof that migrations ran.
DB schema migrations have no automatic rollback. Keep external credentials only
in `/opt/mvserver/mv-garage-api/.env`. No secrets belong in Git.

## Notes
The health check is a liveness check, not an end-to-end auth/database check.
Build-time compileall is not a substitute for integration tests. CI runs
Python unit tests on push; CI failures do not currently gate the server timer.
For production add protected branches / mandatory CI, HTTPS, full DB migration
ledger with checksums, canary/e2e tests and alerts before unattended migrations.

## Service synchronization migration 013

Android service synchronization requires `GET/POST /service/catalog` and
`GET/POST /service/sync`. A 404 on these paths indicates an outdated API image.
The DEV release hook now accepts only known migrations up to 013; it checks
the existing 011/012 schema, backs up DEV, applies 013 transactionally, runs
a rollback-only SQL smoke test, verifies both workshop-protection triggers,
and grants the service API role only the required table privileges.
PROD promotion requires the verified DEV image and 013 schema, makes a
separate PROD backup, applies 013 and verifies its schema and grants before
promoting exactly that DEV image. An image rollback does not roll back SQL.

**Deployment safety:** `.github/workflows/deploy-full.yml` deploys DEV
after push to `main`, but PROD is now an explicit manual workflow dispatch
with the boolean `promote_prod=true` following operator validation. Do not
promote PROD until DEV regression checks, endpoint tests and the PROD backup
plan are confirmed. Merge only after reviewing the release hooks.
The server uses root-owned installed release hooks. After checkout sync,
install the reviewed updates with
`sudo bash /opt/mvserver/mv-garage/deploy/install-runner-dev-permissions.sh`
and `sudo bash /opt/mvserver/mv-garage/deploy/install-runner-prod-permissions.sh`
before launching the release. Never manually run
`approve-migrations` before the SQL has actually been applied and verified.

## Isolated DEV preview before merging migration 013

The existing production database and container stay untouched. An operator
with root access to `mv-docker-01` may run the reviewed
`deploy/preview-dev-service-013.sh` from PR #6 while the server checkout
remains on `main` at commit `5d514fd`. This one-off action checks the
existing pre013 backup, makes another DEV backup, applies migration 013 only
to `mv_garage_dev`, validates it with a rollback-only smoke test, grants
minimal DEV service privileges, builds the checked-out main backend image,
replaces only the DEV Compose service, checks /health and protected routes,
and restores the old DEV image if a validation fails. Database schema changes
are **not** automatically rolled back; the verified backup is retained.

This preview does not edit `main`, change `deployed-commit` or approve
the migration tree for the automated release service. After review and
integration testing, the normal gated release flow will reconcile state.
Never run this script on a different host, branch or source commit.

## Authenticated DEV API integration test

After a successful isolated DEV preview, execute the reviewed Python script
`backend/scripts/dev_service_e2e.py` **only on mv-docker-01** as root. The
script checks the exact DEV image and database name, adds a random temporary
DEV account, primary vehicle and 15-minute hashed session, makes authenticated
GET/POST requests to `http://10.10.10.10:8080/service/catalog` and
`/service/sync`, verifies prices/vehicle association/idempotent replay, then
deletes all of its fixture data. It does not touch PROD or use an existing
user's credentials. Any failure returns a nonzero exit code; if fixture
cleanup fails, the unique account/vehicle IDs are printed for manual review.

## Isolated PROD promotion after DEV live E2E PASS

The DEV live authenticated service API integration test completed on
2026-12-16: catalog GET/POST/GET, event POST/GET, itemized prices,
idempotent replay, fixture cleanup, and unchanged PROD image were verified.
The reviewed `deploy/preview-prod-service-013.sh` one-off promotion validates
the exact same tested DEV image and fixed server checkout, independently backs
up PROD, migrates only `mv_garage_prod` if schema 013 is absent, verifies schema
and narrow API grants, promotes the exact image to the PROD Compose API service,
then checks public /health and unauthenticated service routes. On failure it
attempts an old-image rollback but **does not automatically revert the
transactionally committed database migration** (it is additive). It intentionally
does not bypass normal deployment controls or mark a mismatched release state
as approved. This script is to be executed only after operator review of the
production update; no existing accounts or service records are deleted.
