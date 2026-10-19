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
