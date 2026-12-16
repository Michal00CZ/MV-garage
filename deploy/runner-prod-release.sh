#!/usr/bin/env bash
# PROD deployment after successful DEV deployment. Fixed root-owned entrypoint.
set -Eeuo pipefail
[[ $(id -u) == 0 ]] || exit 1
exec 9>/run/lock/mv-garage-prod-release.lock
flock -n 9 || { echo "Another PROD release is running"; exit 1; }
REPO=/opt/mvserver/mv-garage
PROD=/opt/mvserver/mv-garage-api-prod
DEV=/opt/mvserver/mv-garage-api
DB=mv_garage_prod
CONTAINER=mv-garage-api-prod
git_repo() { /usr/sbin/runuser -u mvadmin -- /usr/bin/git -C "$REPO" "$@"; }
[[ "$(git_repo branch --show-current)" == main ]] || exit 1
git_repo diff --quiet && git_repo diff --cached --quiet || { echo "Uncommitted changes"; exit 1; }
git_repo fetch -q origin main
HEAD=$(git_repo rev-parse HEAD)
if [[ $# -gt 0 ]]; then
  [[ $# == 1 && "$1" =~ ^[0-9a-f]{40}$ && "$1" == "$(git_repo rev-parse HEAD)" ]] || { echo "Release target SHA mismatch; wait for Git sync or start a new workflow"; exit 1; }
fi
[[ "$(git_repo rev-parse HEAD:database/migrations)" == "$(git_repo rev-parse 5d514fd50ec224104a86294d023d66834ceb7798:database/migrations)" ]] || { echo "Unreviewed migration tree; explicit migration release required" >&2; exit 1; }
[[ "$HEAD" == "$(git_repo rev-parse origin/main)" ]] || { echo "Sync not current"; exit 1; }
[[ -f "$PROD/.env" ]] || { echo "PROD .env not found"; exit 1; }
COMPOSE_FILE=""
for candidate in compose.yaml compose.yml docker-compose.yaml docker-compose.yml; do
  if [[ -f "$PROD/$candidate" ]]; then
    COMPOSE_FILE="$PROD/$candidate"
    break
  fi
done
[[ -n "$COMPOSE_FILE" ]] || {
 echo "No PROD Compose file under $PROD. Refusing guessed configuration"; exit 1;
}
echo "Using PROD Compose configuration: $COMPOSE_FILE"
# DEV must actually be running the exact image built for this revision.
DEV_IMAGE=$(docker inspect -f '{{.Config.Image}}' mv-garage-api-dev)
# Deployment reuses its previous image when only deploy/docs files changed.
# Compare actual backend trees before promoting a reused DEV image.
IMAGE_SHA="${DEV_IMAGE#mv-garage-api:}"
[[ "$DEV_IMAGE" == mv-garage-api:* && "$IMAGE_SHA" =~ ^[0-9a-f]{40}$ ]] || {
 echo "DEV image does not contain a pinned Git commit: $DEV_IMAGE"; exit 1;
}
git_repo cat-file -e "$IMAGE_SHA^{commit}" || { echo "DEV image Git commit unavailable"; exit 1; }
git_repo diff --quiet "$IMAGE_SHA" "$HEAD" -- backend/app/ backend/requirements.txt || {
 echo "DEV backend image is stale versus HEAD"; exit 1;
}
[[ "$(cat "$DEV/deployed-commit")" == "$HEAD" ]] || {
 echo "DEV deployed-commit does not match"; exit 1;
}
curl -fsS --max-time 10 http://10.10.10.10:8080/health | grep -q '"status":"ok"' || {
 echo "DEV health failed"; exit 1;
}
dev_schema=$(docker exec mv-postgres-dev psql -XAt -U mvpostgres -d mv_garage_dev \
 -c "SELECT (to_regclass('public.vehicle_local_origins') IS NOT NULL) AND
 (SELECT count(*)=4 FROM information_schema.columns WHERE table_schema='public'
 AND table_name='vehicles' AND column_name IN ('odometer_km','engine','fuel_type','notes'))")
[[ "$dev_schema" == t ]] || { echo "DEV schema 011 incomplete"; exit 1; }
# Check PROD container name, expected compose ownership, and current migration.
docker inspect "$CONTAINER" >/dev/null || { echo "PROD container not found"; exit 1; }
service=$(docker inspect -f '{{index .Config.Labels "com.docker.compose.service"}}' "$CONTAINER")
project=$(docker inspect -f '{{index .Config.Labels "com.docker.compose.project"}}' "$CONTAINER")
[[ "$service" != "<no value>" && "$project" != "<no value>" && -n "$service" && -n "$project" ]] || {
 echo "PROD container not managed by Compose; manual configuration verification required"; exit 1;
}
# Fail if any future migration appears: this release supports up to 013 only.
[[ "$(git_repo ls-tree -r --name-only HEAD database/migrations | tail -n 1)" ==  "database/migrations/013_service_actions_catalog.sql" ]] || {
 echo "New or unexpected migrations; inspect first"; exit 1;
}
existing=$(docker exec mv-postgres-dev psql -XAt -U mvpostgres -d "$DB" -c  "SELECT to_regclass('public.auth_request_rate_limits') IS NOT NULL")
[[ "$existing" == t ]] || { echo "PROD baseline missing"; exit 1; }
columns=$(docker exec mv-postgres-dev psql -XAt -U mvpostgres -d "$DB" -c  "SELECT count(*) FROM information_schema.columns WHERE table_schema='public' AND table_name='vehicles' AND column_name IN ('odometer_km','engine','fuel_type','notes')")
origins=$(docker exec mv-postgres-dev psql -XAt -U mvpostgres -d "$DB" -c  "SELECT to_regclass('public.vehicle_local_origins') IS NOT NULL")
if [[ "$columns" == 0 && "$origins" == f ]]; then
  path="/opt/mvserver/backups/mv-garage/prod-release-$(date -u +%Y%m%dT%H%M%SZ).dump"
  install -d -m 700 /opt/mvserver/backups/mv-garage
  docker exec mv-postgres-dev pg_dump -U mvpostgres -d "$DB" -Fc > "$path"
  test -s "$path"
  docker exec -i mv-postgres-dev pg_restore --list < "$path" >/dev/null
  chmod 600 "$path"
  echo "PROD backup verified: $path"
  docker exec -i mv-postgres-dev psql -X -v ON_ERROR_STOP=1 -U mvpostgres -d "$DB" < "$REPO/database/migrations/011_vehicle_explicit_import.sql"
elif [[ "$columns" != 4 || "$origins" != t ]]; then
  echo "Inconsistent PROD schema; refused"; exit 1
fi
# Fuel syncing uses the existing operations table from migration 003.
# Grant only its required owner-ledger read/append permissions (no UPDATE/DELETE).
docker exec -i mv-postgres-dev psql -X -v ON_ERROR_STOP=1 -U mvpostgres -d mv_garage_prod <<'SQL'
GRANT SELECT, INSERT ON TABLE public.fuel_entries TO mv_garage_prod_api;
SQL
fuel_permissions=$(docker exec mv-postgres-dev psql -XAt -v ON_ERROR_STOP=1 -U mvpostgres -d mv_garage_prod -c "SELECT has_table_privilege('mv_garage_prod_api', 'public.fuel_entries', 'SELECT') AND has_table_privilege('mv_garage_prod_api', 'public.fuel_entries', 'INSERT')")
[[ "$fuel_permissions" == t ]] || { echo "Fuel permissions unavailable in mv_garage_prod"; exit 1; }

# Back up and migrate only after verifying both new tables are absent.
energy=$(docker exec mv-postgres-dev psql -XAt -U mvpostgres -d "$DB" -c "SELECT to_regclass('public.vehicle_energy_sources') IS NOT NULL")
receipt=$(docker exec mv-postgres-dev psql -XAt -U mvpostgres -d "$DB" -c "SELECT to_regclass('public.fuel_receipts') IS NOT NULL")
if [[ "$energy" == f && "$receipt" == f ]]; then
  path="/opt/mvserver/backups/mv-garage/prod-energy-$(date -u +%Y%m%dT%H%M%SZ).dump"
  install -d -m 700 /opt/mvserver/backups/mv-garage
  docker exec mv-postgres-dev pg_dump -U mvpostgres -d "$DB" -Fc > "$path"
  test -s "$path"
  docker exec -i mv-postgres-dev pg_restore --list < "$path" >/dev/null
  chmod 600 "$path"
  echo "Verified PROD energy backup: $path"
  docker exec -i mv-postgres-dev psql -X -v ON_ERROR_STOP=1 -U mvpostgres -d "$DB" < "$REPO/database/migrations/012_energy_fueling_receipts.sql"
elif [[ "$energy" != t || "$receipt" != t ]]; then
  echo "Partial energy migration detected; refusing deployment"; exit 1
fi
docker exec -i mv-postgres-dev psql -X -v ON_ERROR_STOP=1 -U mvpostgres -d "$DB" <<'SQL'
GRANT SELECT, INSERT, UPDATE ON vehicle_energy_sources TO mv_garage_prod_api;
GRANT SELECT, INSERT, UPDATE ON fuel_receipts TO mv_garage_prod_api;
SQL
# Migration 011 was applied by mvpostgres; grant the API role narrow rights
# on the new mapping table. Idempotent and limited to this single relation.
echo "Checking vehicle import mapping table privileges in mv_garage_prod"
docker exec -i mv-postgres-dev psql -X -v ON_ERROR_STOP=1 -U mvpostgres -d mv_garage_prod <<'SQL'
BEGIN;
GRANT SELECT, INSERT ON TABLE public.vehicle_local_origins TO mv_garage_prod_api;
COMMIT;
SELECT
  has_table_privilege('mv_garage_prod_api', 'public.vehicle_local_origins', 'SELECT') AND
  has_table_privilege('mv_garage_prod_api', 'public.vehicle_local_origins', 'INSERT') AS permissions_ok;
SQL
# Do not promote until DEV has both schema 013 and all service API methods.
DB=mv_garage_dev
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
DB=mv_garage_prod
docker exec mv-garage-api-dev python -c "from app.main import app; routes={(r.path,m) for r in app.routes for m in (r.methods or set())}; assert {('/vehicles/{vehicle_id}/metadata','POST'),('/service/catalog','GET'),('/service/catalog','POST'),('/service/sync','GET'),('/service/sync','POST')} <= routes"

# Make a separate PROD backup and apply 013 only when all new tables are absent.
service_state=$(docker exec mv-postgres-dev psql -XAt -v ON_ERROR_STOP=1 -U mvpostgres -d "$DB" -c "SELECT
  (to_regclass('public.service_custom_actions') IS NOT NULL)::int::text ||
  (to_regclass('public.service_record_actions') IS NOT NULL)::int::text ||
  (to_regclass('public.service_record_action_parts') IS NOT NULL)::int::text")
if [[ "$service_state" == 000 ]]; then
  path=/opt/mvserver/backups/mv-garage/prod-service-$(date -u +%Y%m%dT%H%M%SZ).dump
  install -d -m 700 /opt/mvserver/backups/mv-garage
  docker exec mv-postgres-dev pg_dump -U mvpostgres -d "$DB" -Fc > "$path"
  test -s "$path"
  docker exec -i mv-postgres-dev pg_restore --list < "$path" >/dev/null
  chmod 600 "$path"
  echo "Verified PROD service backup: $path"
  docker exec -i mv-postgres-dev psql -X -v ON_ERROR_STOP=1 -U mvpostgres -d "$DB" < "$REPO/database/migrations/013_service_actions_catalog.sql"
elif [[ "$service_state" != 111 ]]; then
  echo "Partial PROD service schema detected ($service_state); refusing deployment" >&2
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
[[ "$service_schema" == t ]] || { echo "PROD service schema 013 incomplete" >&2; exit 1; }
docker exec -i mv-postgres-dev psql -X -v ON_ERROR_STOP=1 -U mvpostgres -d "$DB" <<'SQL'
GRANT SELECT, INSERT, UPDATE ON public.service_custom_actions TO mv_garage_prod_api;
GRANT SELECT, INSERT ON public.service_records TO mv_garage_prod_api;
GRANT SELECT, INSERT ON public.service_record_actions, public.service_record_action_parts TO mv_garage_prod_api;
SQL
service_access=$(docker exec mv-postgres-dev psql -XAt -v ON_ERROR_STOP=1 -U mvpostgres -d "$DB" -c "SELECT
  has_table_privilege('mv_garage_prod_api','public.service_custom_actions','SELECT') AND
  has_table_privilege('mv_garage_prod_api','public.service_custom_actions','INSERT') AND
  has_table_privilege('mv_garage_prod_api','public.service_custom_actions','UPDATE') AND
  has_table_privilege('mv_garage_prod_api','public.service_records','SELECT') AND
  has_table_privilege('mv_garage_prod_api','public.service_records','INSERT') AND
  has_table_privilege('mv_garage_prod_api','public.service_record_actions','SELECT') AND
  has_table_privilege('mv_garage_prod_api','public.service_record_actions','INSERT') AND
  has_table_privilege('mv_garage_prod_api','public.service_record_action_parts','SELECT') AND
  has_table_privilege('mv_garage_prod_api','public.service_record_action_parts','INSERT')")
[[ "$service_access" == t ]] || { echo "PROD service API grants incomplete" >&2; exit 1; }

# Fresh backup before changing the production API, including code-only releases.
umask 077
install -d -m 700 /opt/mvserver/backups/mv-garage
release_backup=$(mktemp /opt/mvserver/backups/mv-garage/prod-release-XXXXXXXX.dump)
docker exec mv-postgres-dev pg_dump -U mvpostgres -d "$DB" -Fc > "$release_backup"
test -s "$release_backup"
docker exec -i mv-postgres-dev pg_restore --list < "$release_backup" >/dev/null
echo "PROD backup verified: $release_backup"

# Deploy with the same tested image; never rebuild a different artifact for PROD.
OLD_IMAGE=$(docker inspect -f '{{.Config.Image}}' "$CONTAINER")
echo "Switching PROD from $OLD_IMAGE to $DEV_IMAGE"
cd "$PROD"
export MV_GARAGE_IMAGE="$DEV_IMAGE"
# Verify actual Compose service exists before changing anything.
docker compose -f "$COMPOSE_FILE" config --services | grep -Fxq "$service" || {
 echo "Container's Compose service missing from stack"; exit 1;
}
if ! docker compose -f "$COMPOSE_FILE" up -d --no-build --no-deps "$service"; then
  MV_GARAGE_IMAGE="$OLD_IMAGE" docker compose -f "$COMPOSE_FILE" up -d --no-build --no-deps "$service" || true
  exit 1
fi
ok=0
for _ in $(seq 1 20); do
  image=$(docker inspect -f '{{.Config.Image}}' "$CONTAINER" 2>/dev/null || true)
  running=$(docker inspect -f '{{.State.Running}}' "$CONTAINER" 2>/dev/null || true)
  if [[ "$image" == "$DEV_IMAGE" && "$running" == true ]]; then
    if curl -fsS --max-time 5 https://mvgarage-api.mvsoftware.cz/health | grep -q '"status":"ok"'; then
      ok=1
      break
    fi
  fi
  sleep 3
done
if [[ "$ok" != 1 ]]; then
  echo "PROD health failed, attempting image rollback" >&2
  MV_GARAGE_IMAGE="$OLD_IMAGE" docker compose -f "$COMPOSE_FILE" up -d --no-build --no-deps "$service" || true
  exit 1
fi
# Do not mark the release as successful if service routes are missing.
if ! docker exec "$CONTAINER" python -c "from app.main import app; routes={(r.path,m) for r in app.routes for m in (r.methods or set())}; assert {('/service/catalog','GET'),('/service/catalog','POST'),('/service/sync','GET'),('/service/sync','POST')} <= routes"; then
  echo "PROD service routes missing; attempting image rollback" >&2
  MV_GARAGE_IMAGE="$OLD_IMAGE" docker compose -f "$COMPOSE_FILE" up -d --no-build --no-deps "$service" || true
  exit 1
fi
# Persist only after the health check passes.
umask 077
ENV_TMP=$(mktemp "$PROD/.env.release.XXXXXX")
sed '/^MV_GARAGE_IMAGE=/d' "$PROD/.env" > "$ENV_TMP"
printf 'MV_GARAGE_IMAGE=%s\n' "$DEV_IMAGE" >> "$ENV_TMP"
chmod 600 "$ENV_TMP"
mv -f "$ENV_TMP" "$PROD/.env"
printf '%s\n' "$HEAD" > "$PROD/deployed-commit.tmp"
mv -f "$PROD/deployed-commit.tmp" "$PROD/deployed-commit"
git_repo rev-parse "$HEAD:database/migrations" > "$PROD/approved-migrations-tree.tmp"
mv -f "$PROD/approved-migrations-tree.tmp" "$PROD/approved-migrations-tree"
echo "PROD running $HEAD, health OK"
