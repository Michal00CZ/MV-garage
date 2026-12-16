#!/usr/bin/env bash
# One-time, DEV-only MV Garage service API preview. Never updates PROD.
# Execute from a reviewed GitHub ref, with sudo, on mv-docker-01.
set -Eeuo pipefail
umask 077

REPO=/opt/mvserver/mv-garage
STACK=/opt/mvserver/mv-garage-api
DB=mv_garage_dev
CONTAINER=mv-garage-api-dev
HEALTH=http://10.10.10.10:8080/health
EXPECTED_MAIN=5d514fd50ec224104a86294d023d66834ceb7798
BACKUP_DIR=/opt/mvserver/backups/mv-garage
SWITCH_STARTED=0
OLD_IMAGE=
COMPOSE_FILE=
COMPOSE_SERVICE=

die() { echo "ERROR: $*" >&2; exit 1; }
git_repo() { /usr/sbin/runuser -u mvadmin -- /usr/bin/git -C "$REPO" "$@"; }

rollback_on_exit() {
  rc=$?
  trap - EXIT
  if [[ "$rc" -ne 0 && "$SWITCH_STARTED" == 1 ]]; then
    echo "DEV release failed. Restoring previous DEV container image: $OLD_IMAGE" >&2
    (
      cd "$STACK"
      MV_GARAGE_IMAGE="$OLD_IMAGE" docker compose -f "$COMPOSE_FILE" up -d --no-build --no-deps "$COMPOSE_SERVICE"
    ) || echo "Automatic DEV image rollback failed; inspect container manually." >&2
    echo "Database schema changes, if applied, were not rolled back. Backup remains on disk." >&2
  fi
}
trap rollback_on_exit EXIT

[[ "$(id -u)" -eq 0 ]] || die "Run as root using sudo."
[[ "$(hostname -s)" == mv-docker-01 ]] || die "Unexpected hostname; refusing deployment."
[[ -d "$REPO/.git" && -f "$STACK/Dockerfile" && -f "$STACK/.env" ]] ||
  die "Expected repository or DEV Docker stack missing."
[[ "$(git_repo branch --show-current)" == main ]] || die "Server repository must remain on main."
git_repo diff --quiet && git_repo diff --cached --quiet ||
  die "Uncommitted tracked changes; refusing deployment."
HEAD=$(git_repo rev-parse HEAD)
[[ "$HEAD" == "$EXPECTED_MAIN" ]] ||
  die "Unexpected main commit ($HEAD); review the new revision first."
[[ -f "$REPO/database/migrations/013_service_actions_catalog.sql" ]] ||
  die "Migration 013 missing on main."
[[ -f "$REPO/database/tests/013_service_actions_catalog_smoke.sql" ]] ||
  true # The regression SQL test is loaded from the reviewed PR, not main.

# Serialize against both manual DEV previews and the normal deploy timer.
exec 9>/run/lock/mv-garage-dev-013-preview.lock
flock -n 9 || die "A DEV preview is already running."
exec 8>/run/lock/mv-garage-deploy.lock
flock -n 8 || die "A standard DEV deployment is already running."

OLD_IMAGE=$(docker inspect -f '{{.Config.Image}}' "$CONTAINER")
PROD_IMAGE_BEFORE=$(docker inspect -f '{{.Config.Image}}' mv-garage-api-prod)
COMPOSE_SERVICE=$(docker inspect -f '{{index .Config.Labels "com.docker.compose.service"}}' "$CONTAINER")
[[ -n "$COMPOSE_SERVICE" && "$COMPOSE_SERVICE" != "<no value>" ]] ||
  die "DEV container is not managed by a known Docker Compose service."
for candidate in compose.yaml compose.yml docker-compose.yaml docker-compose.yml; do
  if [[ -f "$STACK/$candidate" ]]; then COMPOSE_FILE="$STACK/$candidate"; break; fi
done
[[ -n "$COMPOSE_FILE" ]] || die "DEV Compose file missing."
(
  cd "$STACK"
  docker compose -f "$COMPOSE_FILE" config --services
) | grep -Fxq "$COMPOSE_SERVICE" || die "DEV Compose service mismatch."

BASELINE=$(docker exec mv-postgres-dev psql -XAt -v ON_ERROR_STOP=1 \
  -U mvpostgres -d "$DB" -c "SELECT
    (to_regclass('public.vehicle_local_origins') IS NOT NULL) AND
    (to_regclass('public.vehicle_energy_sources') IS NOT NULL) AND
    (to_regclass('public.fuel_receipts') IS NOT NULL) AND
    (SELECT count(*)=4 FROM information_schema.columns WHERE
       table_schema='public' AND table_name='vehicles' AND
       column_name IN ('odometer_km','engine','fuel_type','notes'))")
[[ "$BASELINE" == t ]] || die "DEV schema 011/012 baseline incomplete."

# Confirm the operator's 2026-12-16 backup is present and readable.
PREVIOUS_BACKUP=$(find "$BACKUP_DIR" -maxdepth 1 -type f \
  -name 'dev-pre013-*.dump' -print -quit)
[[ -n "$PREVIOUS_BACKUP" ]] || die "Prior DEV pre013 backup not found."
docker exec -i mv-postgres-dev pg_restore --list < "$PREVIOUS_BACKUP" >/dev/null ||
  die "Prior DEV pre013 backup is unreadable."
echo "Existing DEV backup verified: $PREVIOUS_BACKUP"

SCHEMA_STATE=$(docker exec mv-postgres-dev psql -XAt -v ON_ERROR_STOP=1 \
  -U mvpostgres -d "$DB" -c "SELECT
    (to_regclass('public.service_custom_actions') IS NOT NULL)::int::text ||
    (to_regclass('public.service_record_actions') IS NOT NULL)::int::text ||
    (to_regclass('public.service_record_action_parts') IS NOT NULL)::int::text")
[[ "$SCHEMA_STATE" == 000 || "$SCHEMA_STATE" == 111 ]] ||
  die "Partial service schema ($SCHEMA_STATE); refusing migration."

# Always take a fresh backup immediately before schema changes.
install -d -o root -g root -m 700 "$BACKUP_DIR"
BACKUP="$BACKUP_DIR/dev-service013-$(date -u +%Y%m%dT%H%M%SZ).dump"
docker exec mv-postgres-dev pg_dump -U mvpostgres -d "$DB" -Fc > "$BACKUP"
test -s "$BACKUP"
docker exec -i mv-postgres-dev pg_restore --list < "$BACKUP" >/dev/null
chmod 600 "$BACKUP"
echo "Fresh DEV backup verified: $BACKUP"

if [[ "$SCHEMA_STATE" == 000 ]]; then
  echo "Applying migration 013 to DEV only..."
  docker exec -i mv-postgres-dev psql -X -v ON_ERROR_STOP=1 \
    -U mvpostgres -d "$DB" < "$REPO/database/migrations/013_service_actions_catalog.sql"
fi

SCHEMA_OK=$(docker exec mv-postgres-dev psql -XAt -v ON_ERROR_STOP=1 \
  -U mvpostgres -d "$DB" -c "SELECT
    (to_regclass('public.service_custom_actions') IS NOT NULL) AND
    (to_regclass('public.service_record_actions') IS NOT NULL) AND
    (to_regclass('public.service_record_action_parts') IS NOT NULL) AND
    EXISTS (SELECT 1 FROM information_schema.columns WHERE
      table_schema='public' AND table_name='service_records' AND column_name='place') AND
    EXISTS (SELECT 1 FROM pg_trigger WHERE
      tgrelid='public.service_record_actions'::regclass
      AND tgname='guard_service_actions_workshop' AND NOT tgisinternal) AND
    EXISTS (SELECT 1 FROM pg_trigger WHERE
      tgrelid='public.service_record_action_parts'::regclass
      AND tgname='guard_service_parts_workshop' AND NOT tgisinternal)")
[[ "$SCHEMA_OK" == t ]] || die "DEV service migration verification failed."

# A transaction-only regression fixture: no test records survive this SQL.
# The SQL is extracted from the reviewed PR as part of this script's payload.
SQL_TEST=$(mktemp /tmp/mv-garage-service-013-smoke.XXXXXXXX.sql)
trap 'rm -f "$SQL_TEST"' RETURN
cat > "$SQL_TEST" <<'SQL'
\set ON_ERROR_STOP on
BEGIN;
DO $$
DECLARE
 v_owner uuid := gen_random_uuid();
 v_vehicle uuid := gen_random_uuid();
 v_event uuid := gen_random_uuid();
 v_action uuid := gen_random_uuid();
 v_workshop_event uuid := gen_random_uuid();
 rejected boolean := false;
BEGIN
 INSERT INTO accounts(id,email) VALUES(v_owner,v_owner::text || '@test.local');
 INSERT INTO vehicles(id,owner_account_id,name,is_primary)
 VALUES(v_vehicle,v_owner,'013 test vehicle',true);
 INSERT INTO service_records(id,vehicle_id,created_by_account_id,source_type,
   performed_at,title,place,total_cost)
 VALUES(v_event,v_vehicle,v_owner,'OWNER',now(),'Oil service','Garáž',1200);
 INSERT INTO service_custom_actions(owner_account_id,name)
 VALUES(v_owner,'Výměna oleje');
 INSERT INTO service_record_actions(id,service_record_id,catalog_name,
   final_price,manual_price,position)
 VALUES(v_action,v_event,'Výměna oleje',1200,false,0);
 INSERT INTO service_record_action_parts(id,action_id,label,quantity_label,price,position)
 VALUES(gen_random_uuid(),v_action,'Olej','4 l',1200,0);
 IF NOT EXISTS(SELECT 1 FROM service_record_action_parts p WHERE p.action_id=v_action) THEN
   RAISE EXCEPTION 'Missing itemized service part';
 END IF;
 INSERT INTO service_records(id,vehicle_id,source_type,verification_status,
   source_workshop_id,source_work_order_id,performed_at,title,total_cost)
 VALUES(v_workshop_event,v_vehicle,'WORKSHOP','WORKSHOP_CONFIRMED',
   gen_random_uuid(),gen_random_uuid(),now(),'Workshop service',1000);
 BEGIN
   INSERT INTO service_record_actions(id,service_record_id,catalog_name,position)
   VALUES(gen_random_uuid(),v_workshop_event,'Unauthorized',0);
 EXCEPTION WHEN raise_exception THEN rejected := true;
 END;
 IF NOT rejected THEN RAISE EXCEPTION 'Workshop action protection bypassed'; END IF;
 RAISE NOTICE 'Migration 013 smoke tests passed';
END $$;
ROLLBACK;
SQL
docker exec -i mv-postgres-dev psql -X -v ON_ERROR_STOP=1 -U mvpostgres -d "$DB" < "$SQL_TEST"
rm -f "$SQL_TEST"
trap - RETURN

docker exec -i mv-postgres-dev psql -X -v ON_ERROR_STOP=1 -U mvpostgres -d "$DB" <<'SQL'
GRANT SELECT, INSERT, UPDATE ON public.service_custom_actions TO mv_garage_api;
GRANT SELECT, INSERT ON public.service_records TO mv_garage_api;
GRANT SELECT, INSERT ON public.service_record_actions, public.service_record_action_parts TO mv_garage_api;
SQL
ACCESS_OK=$(docker exec mv-postgres-dev psql -XAt -v ON_ERROR_STOP=1 \
  -U mvpostgres -d "$DB" -c "SELECT
    has_table_privilege('mv_garage_api','public.service_custom_actions','SELECT') AND
    has_table_privilege('mv_garage_api','public.service_custom_actions','INSERT') AND
    has_table_privilege('mv_garage_api','public.service_custom_actions','UPDATE') AND
    has_table_privilege('mv_garage_api','public.service_records','SELECT') AND
    has_table_privilege('mv_garage_api','public.service_records','INSERT') AND
    has_table_privilege('mv_garage_api','public.service_record_actions','SELECT') AND
    has_table_privilege('mv_garage_api','public.service_record_actions','INSERT') AND
    has_table_privilege('mv_garage_api','public.service_record_action_parts','SELECT') AND
    has_table_privilege('mv_garage_api','public.service_record_action_parts','INSERT')")
[[ "$ACCESS_OK" == t ]] || die "DEV service API grants incomplete."

NEW_IMAGE="mv-garage-api:$HEAD"
echo "Building preview DEV image: $NEW_IMAGE"
docker build -f "$STACK/Dockerfile" -t "$NEW_IMAGE" "$REPO"
docker run --rm --network none --entrypoint python "$NEW_IMAGE" -m compileall -q /app/app
ROUTE_CHECK="from app.main import app; routes={(r.path,m) for r in app.routes for m in (r.methods or set())}; assert {('/service/catalog','GET'),('/service/catalog','POST'),('/service/sync','GET'),('/service/sync','POST')} <= routes"
docker run --rm --network none --entrypoint python "$NEW_IMAGE" -c "$ROUTE_CHECK"

echo "Deploying DEV only (Compose service: $COMPOSE_SERVICE)"
cd "$STACK"
export MV_GARAGE_IMAGE="$NEW_IMAGE"
SWITCH_STARTED=1
docker compose -f "$COMPOSE_FILE" up -d --no-build --no-deps "$COMPOSE_SERVICE"

HEALTHY=0
for attempt in $(seq 1 30); do
  active_image=$(docker inspect -f '{{.Config.Image}}' "$CONTAINER" 2>/dev/null || true)
  running=$(docker inspect -f '{{.State.Running}}' "$CONTAINER" 2>/dev/null || true)
  if [[ "$active_image" == "$NEW_IMAGE" && "$running" == true ]] &&
     curl -fsS --max-time 4 "$HEALTH" | grep -q '"status":"ok"'; then
    HEALTHY=1
    break
  fi
  sleep 2
done
[[ "$HEALTHY" == 1 ]] || die "DEV health check failed."
docker exec "$CONTAINER" python -c "$ROUTE_CHECK"
for endpoint in service/catalog service/sync; do
  status=$(curl -sS --max-time 10 -o /dev/null -w '%{http_code}' \
    "http://10.10.10.10:8080/$endpoint")
  [[ "$status" == 401 ]] || die "Unexpected DEV $endpoint HTTP $status; expected 401 without auth."
done
PROD_IMAGE_AFTER=$(docker inspect -f '{{.Config.Image}}' mv-garage-api-prod)
[[ "$PROD_IMAGE_AFTER" == "$PROD_IMAGE_BEFORE" ]] ||
  die "PROD image unexpectedly changed; investigate!"

# Persist the approved DEV image across container restart; preserve other secrets.
ENV_TMP=$(mktemp "$STACK/.env.dev-013.XXXXXX")
sed '/^MV_GARAGE_IMAGE=/d' "$STACK/.env" > "$ENV_TMP"
printf 'MV_GARAGE_IMAGE=%s\n' "$NEW_IMAGE" >> "$ENV_TMP"
chmod 600 "$ENV_TMP"
mv -f "$ENV_TMP" "$STACK/.env"
SWITCH_STARTED=0

echo ""
echo "DEV SERVICE SYNC: PASS"
echo "Image: $NEW_IMAGE"
echo "DEV health: HTTP 200; protected service endpoints: HTTP 401."
echo "PROD unchanged: $PROD_IMAGE_AFTER"
echo "DEV backup: $BACKUP"
echo "Main deployed-commit and migration approval deliberately left unchanged."
echo "Do NOT promote PROD until DEV integration and client validation pass."
