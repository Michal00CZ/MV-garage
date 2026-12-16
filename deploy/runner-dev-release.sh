#!/usr/bin/env bash
# Root-owned, narrow DEV-only deployment hook for MV Garage GitHub runner.
set -Eeuo pipefail
[[ $(id -u) == 0 ]] || exit 1
REPO=/opt/mvserver/mv-garage
STACK=/opt/mvserver/mv-garage-api
DB=mv_garage_dev
MIG=011_vehicle_explicit_import.sql
LOCK=/run/lock/mv-garage-dev-release.lock
exec 9>"$LOCK"
flock -n 9 || { echo "DEV release already in progress"; exit 1; }
git_repo() { /usr/sbin/runuser -u mvadmin -- /usr/bin/git -C "$REPO" "$@"; }
# Never deploy a dirty, unreviewed filesystem or non-main ref.
[[ "$(git_repo branch --show-current)" == main ]] || { echo "Not on main"; exit 1; }
git_repo diff --quiet && git_repo diff --cached --quiet || { echo "Dirty tracked tree"; exit 1; }
git_repo fetch --quiet origin main
if [[ $# -gt 0 ]]; then
  [[ $# == 1 && "$1" =~ ^[0-9a-f]{40}$ && "$1" == "$(git_repo rev-parse HEAD)" ]] || { echo "Release target SHA mismatch; wait for Git sync or start a new workflow"; exit 1; }
fi
[[ "$(git_repo rev-parse HEAD)" == "$(git_repo rev-parse origin/main)" ]] || {
  echo "Git sync has not caught up; retry when main HEAD is synced"; exit 1;
}
# Do not approve a surprise migration set; only known migrations 001..013.
current_files=$(git_repo ls-tree -r --name-only HEAD database/migrations)
while IFS= read -r path; do
  case "$path" in
    database/migrations/00[1-9]_*.sql|database/migrations/010_auth_request_rate_limits.sql|database/migrations/011_vehicle_explicit_import.sql|database/migrations/012_energy_fueling_receipts.sql|database/migrations/013_service_actions_catalog.sql) ;;
    *) echo "Unexpected migration $path"; exit 1;;
  esac
done <<< "$current_files"
[[ -f "$REPO/database/migrations/$MIG" ]] || { echo "Missing 011"; exit 1; }
# Require that previous database migrations 001-010 were approved already, or 011 approved.
approved=$(cat "$STACK/approved-migrations-tree" 2>/dev/null || true)
current=$(git_repo rev-parse HEAD:database/migrations)
[[ "$(git_repo rev-parse HEAD:database/migrations)" == "$(git_repo rev-parse 5d514fd50ec224104a86294d023d66834ceb7798:database/migrations)" ]] || { echo "Unreviewed migration tree; explicit migration release required" >&2; exit 1; }
previous=$(git_repo rev-parse HEAD:database/migrations/010_auth_request_rate_limits.sql)
[[ -n "$approved" ]] || { echo "No migration approval state"; exit 1; }
# The existing DEV database is known to have 001..010; validate using the schema.
existing=$(docker exec mv-postgres-dev psql -XAt -U mvpostgres -d "$DB" \
  -c "SELECT to_regclass('public.auth_request_rate_limits') IS NOT NULL")
[[ "$existing" == t ]] || { echo "DEV migration 010 missing"; exit 1; }
column=$(docker exec mv-postgres-dev psql -XAt -U mvpostgres -d "$DB" \
 -c "SELECT count(*) FROM information_schema.columns WHERE table_schema='public' AND table_name='vehicles' AND column_name IN ('odometer_km','engine','fuel_type','notes')")
origin=$(docker exec mv-postgres-dev psql -XAt -U mvpostgres -d "$DB" \
 -c "SELECT to_regclass('public.vehicle_local_origins') IS NOT NULL")
if [[ "$column" == 0 && "$origin" == f ]]; then
  BACKUP=/opt/mvserver/backups/mv-garage/dev-release-$(date -u +%Y%m%dT%H%M%SZ).dump
  install -d -m 700 /opt/mvserver/backups/mv-garage
  docker exec mv-postgres-dev pg_dump -U mvpostgres -d "$DB" -Fc > "$BACKUP"
  test -s "$BACKUP"
  docker exec -i mv-postgres-dev pg_restore --list < "$BACKUP" >/dev/null
  chmod 600 "$BACKUP"
  echo "Verified backup: $BACKUP"
  echo "Applying DEV migration 011"
  docker exec -i mv-postgres-dev psql -X -v ON_ERROR_STOP=1 -U mvpostgres -d "$DB" \
    < "$REPO/database/migrations/$MIG"
elif [[ "$column" != 4 || "$origin" != t ]]; then
  echo "Partial migration schema detected, refusing deployment"; exit 1
fi
# Fuel syncing uses the existing operations table from migration 003.
# Grant only its required owner-ledger read/append permissions (no UPDATE/DELETE).
docker exec -i mv-postgres-dev psql -X -v ON_ERROR_STOP=1 -U mvpostgres -d mv_garage_dev <<'SQL'
GRANT SELECT, INSERT ON TABLE public.fuel_entries TO mv_garage_api;
SQL
fuel_permissions=$(docker exec mv-postgres-dev psql -XAt -v ON_ERROR_STOP=1 -U mvpostgres -d mv_garage_dev -c "SELECT has_table_privilege('mv_garage_api', 'public.fuel_entries', 'SELECT') AND has_table_privilege('mv_garage_api', 'public.fuel_entries', 'INSERT')")
[[ "$fuel_permissions" == t ]] || { echo "Fuel permissions unavailable in mv_garage_dev"; exit 1; }

# Migration 012 must be applied on DEV before backend code can use its tables.
energy=$(docker exec mv-postgres-dev psql -XAt -U mvpostgres -d "$DB" -c "SELECT to_regclass('public.vehicle_energy_sources') IS NOT NULL")
receipt=$(docker exec mv-postgres-dev psql -XAt -U mvpostgres -d "$DB" -c "SELECT to_regclass('public.fuel_receipts') IS NOT NULL")
if [[ "$energy" == f && "$receipt" == f ]]; then
  BACKUP=/opt/mvserver/backups/mv-garage/dev-energy-$(date -u +%Y%m%dT%H%M%SZ).dump
  docker exec mv-postgres-dev pg_dump -U mvpostgres -d "$DB" -Fc > "$BACKUP"
  test -s "$BACKUP"
  docker exec -i mv-postgres-dev pg_restore --list < "$BACKUP" >/dev/null
  chmod 600 "$BACKUP"
  echo "Verified DEV energy backup: $BACKUP"
  docker exec -i mv-postgres-dev psql -X -v ON_ERROR_STOP=1 -U mvpostgres -d "$DB" < "$REPO/database/migrations/012_energy_fueling_receipts.sql"
elif [[ "$energy" != t || "$receipt" != t ]]; then
  echo "Partial energy migration detected; refusing deployment"; exit 1
fi
docker exec -i mv-postgres-dev psql -X -v ON_ERROR_STOP=1 -U mvpostgres -d "$DB" <<'SQL'
GRANT SELECT, INSERT, UPDATE ON vehicle_energy_sources TO mv_garage_api;
GRANT SELECT, INSERT, UPDATE ON fuel_receipts TO mv_garage_api;
SQL
# Migration 011 was applied by mvpostgres; grant the API role narrow rights
# on the new mapping table. Idempotent and limited to this single relation.
echo "Checking vehicle import mapping table privileges in mv_garage_dev"
docker exec -i mv-postgres-dev psql -X -v ON_ERROR_STOP=1 -U mvpostgres -d mv_garage_dev <<'SQL'
BEGIN;
GRANT SELECT, INSERT ON TABLE public.vehicle_local_origins TO mv_garage_api;
COMMIT;
SELECT
  has_table_privilege('mv_garage_api', 'public.vehicle_local_origins', 'SELECT') AND
  has_table_privilege('mv_garage_api', 'public.vehicle_local_origins', 'INSERT') AS permissions_ok;
SQL
# Migration 013 is applied to DEV after a verified backup, before approval.
service_state=$(docker exec mv-postgres-dev psql -XAt -v ON_ERROR_STOP=1 -U mvpostgres -d "$DB" -c "SELECT
  (to_regclass('public.service_custom_actions') IS NOT NULL)::int::text ||
  (to_regclass('public.service_record_actions') IS NOT NULL)::int::text ||
  (to_regclass('public.service_record_action_parts') IS NOT NULL)::int::text")
if [[ "$service_state" == 000 ]]; then
  BACKUP=/opt/mvserver/backups/mv-garage/dev-service-$(date -u +%Y%m%dT%H%M%SZ).dump
  install -d -m 700 /opt/mvserver/backups/mv-garage
  docker exec mv-postgres-dev pg_dump -U mvpostgres -d "$DB" -Fc > "$BACKUP"
  test -s "$BACKUP"
  docker exec -i mv-postgres-dev pg_restore --list < "$BACKUP" >/dev/null
  chmod 600 "$BACKUP"
  echo "Verified DEV service backup: $BACKUP"
  docker exec -i mv-postgres-dev psql -X -v ON_ERROR_STOP=1 -U mvpostgres -d "$DB" < "$REPO/database/migrations/013_service_actions_catalog.sql"
elif [[ "$service_state" != 111 ]]; then
  echo "Partial DEV service schema detected ($service_state); refusing deployment" >&2
  exit 1
fi
service_schema=$(docker exec mv-postgres-dev psql -XAt -v ON_ERROR_STOP=1 -U mvpostgres -d "$DB" -c "SELECT
  (to_regclass('public.service_custom_actions') IS NOT NULL) AND
  (to_regclass('public.service_record_actions') IS NOT NULL) AND
  (to_regclass('public.service_record_action_parts') IS NOT NULL) AND
  EXISTS(SELECT 1 FROM information_schema.columns WHERE
    table_schema='public' AND table_name='service_records' AND column_name='place') AND
  EXISTS(SELECT 1 FROM pg_trigger WHERE tgrelid='public.service_record_actions'::regclass
    AND tgname='guard_service_actions_workshop' AND NOT tgisinternal) AND
  EXISTS(SELECT 1 FROM pg_trigger WHERE tgrelid='public.service_record_action_parts'::regclass
    AND tgname='guard_service_parts_workshop' AND NOT tgisinternal)")
[[ "$service_schema" == t ]] || { echo "DEV service schema 013 incomplete" >&2; exit 1; }
# Rollback-only SQL regression; leaves no test records in DEV.
docker exec -i mv-postgres-dev psql -X -v ON_ERROR_STOP=1 -U mvpostgres -d "$DB" < "$REPO/database/tests/013_service_actions_catalog_smoke.sql"
docker exec -i mv-postgres-dev psql -X -v ON_ERROR_STOP=1 -U mvpostgres -d "$DB" <<'SQL'
GRANT SELECT, INSERT, UPDATE ON public.service_custom_actions TO mv_garage_api;
GRANT SELECT, INSERT ON public.service_records TO mv_garage_api;
GRANT SELECT, INSERT ON public.service_record_actions, public.service_record_action_parts TO mv_garage_api;
SQL
service_access=$(docker exec mv-postgres-dev psql -XAt -v ON_ERROR_STOP=1 -U mvpostgres -d "$DB" -c "SELECT
  has_table_privilege('mv_garage_api','public.service_custom_actions','SELECT') AND
  has_table_privilege('mv_garage_api','public.service_custom_actions','INSERT') AND
  has_table_privilege('mv_garage_api','public.service_custom_actions','UPDATE') AND
  has_table_privilege('mv_garage_api','public.service_records','SELECT') AND
  has_table_privilege('mv_garage_api','public.service_records','INSERT') AND
  has_table_privilege('mv_garage_api','public.service_record_actions','SELECT') AND
  has_table_privilege('mv_garage_api','public.service_record_actions','INSERT') AND
  has_table_privilege('mv_garage_api','public.service_record_action_parts','SELECT') AND
  has_table_privilege('mv_garage_api','public.service_record_action_parts','INSERT')")
[[ "$service_access" == t ]] || { echo "DEV service API grants incomplete" >&2; exit 1; }

# Approve only the now-validated migration tree for DEV. No PROD approval.
printf '%s\n' "$current" > "$STACK/approved-migrations-tree.tmp"
chmod 600 "$STACK/approved-migrations-tree.tmp"
mv -f "$STACK/approved-migrations-tree.tmp" "$STACK/approved-migrations-tree"
echo "DEV migration approved, starting existing deployment service"
systemctl start mv-garage-deploy.service
systemctl is-failed --quiet mv-garage-deploy.service && { echo "Deploy failed"; exit 1; }
# Verify the newly deployed image actually exposes all service endpoints.
docker exec mv-garage-api-dev python -c "from app.main import app; routes={(r.path,m) for r in app.routes for m in (r.methods or set())}; assert {('/vehicles/{vehicle_id}/metadata','POST'),('/service/catalog','GET'),('/service/catalog','POST'),('/service/sync','GET'),('/service/sync','POST')} <= routes"
HEAD=$(git_repo rev-parse HEAD)
[[ "$(cat "$STACK/deployed-commit")" == "$HEAD" ]] || { echo "DEV deployment state mismatch"; exit 1; }
image=$(docker inspect -f '{{.Config.Image}}' mv-garage-api-dev)
image_sha=${image#mv-garage-api:}
[[ "$image_sha" =~ ^[0-9a-f]{40}$ ]] || exit 1
git_repo diff --quiet "$image_sha" "$HEAD" -- backend/app/ backend/requirements.txt || { echo "DEV backend differs from HEAD"; exit 1; }
MV_GARAGE_E2E_IMAGE="$image" python3 "$REPO/backend/scripts/dev_service_e2e.py"
echo "DEV release and authenticated E2E finished"
