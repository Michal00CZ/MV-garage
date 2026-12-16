#!/usr/bin/env bash
# One-time, PROD-only MV Garage service sync migration and image promotion.
# Requires successful DEV integration test and the exact verified DEV image.
# Refuses unexpected host, git commit, containers or partial database schemas.
set -Eeuo pipefail
umask 077

REPO=/opt/mvserver/mv-garage
DEV=/opt/mvserver/mv-garage-api
PROD=/opt/mvserver/mv-garage-api-prod
DB=mv_garage_prod
CONTAINER=mv-garage-api-prod
EXPECTED_MAIN=5d514fd50ec224104a86294d023d66834ceb7798
EXPECTED_IMAGE=mv-garage-api:5d514fd50ec224104a86294d023d66834ceb7798
EXPECTED_OLD_IMAGE=mv-garage-api:b6c88b0f6ce1a98f0deaa65a82aa607ff9f6592c
BACKUP_DIR=/opt/mvserver/backups/mv-garage
HEALTH=https://mvgarage-api.mvsoftware.cz/health

git_repo() { /usr/sbin/runuser -u mvadmin -- /usr/bin/git -C "$REPO" "$@"; }
die() { echo "ERROR: $*" >&2; exit 1; }
image_of() { docker inspect -f '{{.Config.Image}}' "$1"; }
health_http_code() {
  curl -4 -sS --max-time 10 -o /dev/null -w '%{http_code}' "$1" 2>/dev/null || true
}

SWITCH_STARTED=0
OLD_IMAGE=
COMPOSE_FILE=
COMPOSE_SERVICE=
rollback_on_exit() {
  local rc=$?
  trap - EXIT
  if [[ "$rc" -ne 0 && "$SWITCH_STARTED" == 1 ]]; then
    echo "PROD deploy failed. Attempting to restore original image: $OLD_IMAGE" >&2
    (
      cd "$PROD"
      MV_GARAGE_IMAGE="$OLD_IMAGE" docker compose -f "$COMPOSE_FILE" up -d --no-build --no-deps "$COMPOSE_SERVICE"
    ) || echo "PROD image rollback failed; manual intervention required." >&2
    echo "PROD database migration 013, if committed, remains applied. Verified backup is retained." >&2
  fi
}
trap rollback_on_exit EXIT

[[ "$(id -u)" == 0 ]] || die "Run using sudo on mv-docker-01."
[[ "$(hostname -s)" == mv-docker-01 ]] || die "Unexpected host; refusing."
[[ -d "$REPO/.git" && -f "$PROD/.env" && -f "$DEV/.env" ]] ||
  die "Expected checkout or Compose stack missing."
[[ "$(git_repo branch --show-current)" == main ]] || die "Repository not on main."
git_repo diff --quiet && git_repo diff --cached --quiet ||
  die "Uncommitted tracked changes; refusing."
HEAD=$(git_repo rev-parse HEAD)
[[ "$HEAD" == "$EXPECTED_MAIN" ]] ||
  die "Server main commit changed ($HEAD); review before promoting."
[[ -f "$REPO/database/migrations/013_service_actions_catalog.sql" ]] ||
  die "Migration 013 missing on main."

# Serialize against both deployment hooks and any previous preview.
exec 9>/run/lock/mv-garage-prod-service013.lock
flock -n 9 || die "Another service013 PROD promotion is running."
exec 8>/run/lock/mv-garage-prod-release.lock
flock -n 8 || die "Normal PROD promotion is running."

OLD_IMAGE=$(image_of "$CONTAINER")
[[ "$OLD_IMAGE" == "$EXPECTED_OLD_IMAGE" ]] ||
  die "PROD no longer runs expected old image ($OLD_IMAGE); refusing."
[[ "$(image_of mv-garage-api-dev)" == "$EXPECTED_IMAGE" ]] ||
  die "DEV does not run exactly the image verified by the integration test."
docker image inspect "$EXPECTED_IMAGE" >/dev/null ||
  die "Verified DEV Docker image missing from local cache."
ROUTE_CHECK="from app.main import app; routes={(r.path,m) for r in app.routes for m in (r.methods or set())}; assert {('/service/catalog','GET'),('/service/catalog','POST'),('/service/sync','GET'),('/service/sync','POST')} <= routes"
docker exec mv-garage-api-dev python -c "$ROUTE_CHECK"
[[ "$(health_http_code http://10.10.10.10:8080/health)" == 200 ]] ||
  die "DEV health check is not HTTP 200."
for endpoint in service/catalog service/sync; do
  [[ "$(health_http_code "http://10.10.10.10:8080/$endpoint")" == 401 ]] ||
    die "DEV $endpoint not protected by authentication."
done

COMPOSE_SERVICE=$(docker inspect -f '{{index .Config.Labels "com.docker.compose.service"}}' "$CONTAINER")
[[ -n "$COMPOSE_SERVICE" && "$COMPOSE_SERVICE" != "<no value>" ]] ||
  die "PROD container has no recognized Compose service."
for candidate in compose.yaml compose.yml docker-compose.yaml docker-compose.yml; do
  if [[ -f "$PROD/$candidate" ]]; then COMPOSE_FILE="$PROD/$candidate"; break; fi
done
[[ -n "$COMPOSE_FILE" ]] || die "PROD Compose file not found."
(
  cd "$PROD"
  docker compose -f "$COMPOSE_FILE" config --services
) | grep -Fxq "$COMPOSE_SERVICE" ||
  die "PROD Compose config does not contain expected service."

# Verify the existing PROD schema 011/012 and DEV schema 013.
BASELINE=$(docker exec mv-postgres-dev psql -XAt -v ON_ERROR_STOP=1 \
  -U mvpostgres -d "$DB" -c "SELECT
    (to_regclass('public.vehicle_local_origins') IS NOT NULL) AND
    (to_regclass('public.vehicle_energy_sources') IS NOT NULL) AND
    (to_regclass('public.fuel_receipts') IS NOT NULL) AND
    (SELECT count(*)=4 FROM information_schema.columns WHERE
      table_schema='public' AND table_name='vehicles' AND
      column_name IN ('odometer_km','engine','fuel_type','notes'))")
[[ "$BASELINE" == t ]] || die "PROD schema baseline 011/012 incomplete."
DEV_SCHEMA=$(docker exec mv-postgres-dev psql -XAt -v ON_ERROR_STOP=1 \
  -U mvpostgres -d mv_garage_dev -c "SELECT
    (to_regclass('public.service_custom_actions') IS NOT NULL) AND
    (to_regclass('public.service_record_actions') IS NOT NULL) AND
    (to_regclass('public.service_record_action_parts') IS NOT NULL) AND
    EXISTS (SELECT 1 FROM information_schema.columns WHERE
      table_schema='public' AND table_name='service_records' AND column_name='place')")
[[ "$DEV_SCHEMA" == t ]] || die "DEV service 013 schema is not ready."
STATE=$(docker exec mv-postgres-dev psql -XAt -v ON_ERROR_STOP=1 \
  -U mvpostgres -d "$DB" -c "SELECT
    (to_regclass('public.service_custom_actions') IS NOT NULL)::int::text ||
    (to_regclass('public.service_record_actions') IS NOT NULL)::int::text ||
    (to_regclass('public.service_record_action_parts') IS NOT NULL)::int::text")
[[ "$STATE" == 000 || "$STATE" == 111 ]] ||
  die "Partial PROD service schema ($STATE). Refusing to migrate."

# No production writes before a fresh, checked backup.
install -d -o root -g root -m 700 "$BACKUP_DIR"
BACKUP="$BACKUP_DIR/prod-service013-$(date -u +%Y%m%dT%H%M%SZ).dump"
docker exec mv-postgres-dev pg_dump -U mvpostgres -d "$DB" -Fc > "$BACKUP"
test -s "$BACKUP" || die "PROD backup is empty."
docker exec -i mv-postgres-dev pg_restore --list < "$BACKUP" >/dev/null ||
  die "PROD backup cannot be read."
chmod 600 "$BACKUP"
echo "Verified separate PROD backup: $BACKUP"

if [[ "$STATE" == 000 ]]; then
  echo "Applying migration 013 to PROD ..."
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
[[ "$SCHEMA_OK" == t ]] || die "PROD service schema verification failed."

docker exec -i mv-postgres-dev psql -X -v ON_ERROR_STOP=1 \
  -U mvpostgres -d "$DB" <<'SQL'
GRANT SELECT, INSERT, UPDATE ON public.service_custom_actions TO mv_garage_prod_api;
GRANT SELECT, INSERT ON public.service_records TO mv_garage_prod_api;
GRANT SELECT, INSERT ON public.service_record_actions, public.service_record_action_parts TO mv_garage_prod_api;
SQL
ACCESS_OK=$(docker exec mv-postgres-dev psql -XAt -v ON_ERROR_STOP=1 \
  -U mvpostgres -d "$DB" -c "SELECT
    has_table_privilege('mv_garage_prod_api','public.service_custom_actions','SELECT') AND
    has_table_privilege('mv_garage_prod_api','public.service_custom_actions','INSERT') AND
    has_table_privilege('mv_garage_prod_api','public.service_custom_actions','UPDATE') AND
    has_table_privilege('mv_garage_prod_api','public.service_records','SELECT') AND
    has_table_privilege('mv_garage_prod_api','public.service_records','INSERT') AND
    has_table_privilege('mv_garage_prod_api','public.service_record_actions','SELECT') AND
    has_table_privilege('mv_garage_prod_api','public.service_record_actions','INSERT') AND
    has_table_privilege('mv_garage_prod_api','public.service_record_action_parts','SELECT') AND
    has_table_privilege('mv_garage_prod_api','public.service_record_action_parts','INSERT')")
[[ "$ACCESS_OK" == t ]] || die "PROD service database privileges insufficient."

echo "Promoting the exact tested DEV Docker image to PROD."
cd "$PROD"
export MV_GARAGE_IMAGE="$EXPECTED_IMAGE"
SWITCH_STARTED=1
docker compose -f "$COMPOSE_FILE" up -d --no-build --no-deps "$COMPOSE_SERVICE"

# Recheck Docker image and all public endpoints. A temporary tunnel outage
# is retried; an unexpected response eventually causes old-image rollback.
VERIFIED=0
for attempt in $(seq 1 30); do
  current_image=$(image_of "$CONTAINER" 2>/dev/null || true)
  running=$(docker inspect -f '{{.State.Running}}' "$CONTAINER" 2>/dev/null || true)
  if [[ "$current_image" == "$EXPECTED_IMAGE" && "$running" == true ]]; then
    health=$(health_http_code "$HEALTH")
    catalog=$(health_http_code https://mvgarage-api.mvsoftware.cz/service/catalog)
    service=$(health_http_code https://mvgarage-api.mvsoftware.cz/service/sync)
    vehicles=$(health_http_code https://mvgarage-api.mvsoftware.cz/vehicles)
    if [[ "$health" == 200 && "$catalog" == 401 && "$service" == 401 && "$vehicles" == 401 ]]; then
      VERIFIED=1
      break
    fi
  fi
  sleep 3
done
[[ "$VERIFIED" == 1 ]] || die "PROD API failed public health/auth/service route verification."
docker exec "$CONTAINER" python -c "$ROUTE_CHECK" ||
  die "PROD backend lacks service routes after promotion."

# Preserve existing secrets and settings: replace only MV_GARAGE_IMAGE.
ENV_TMP=$(mktemp "$PROD/.env.service013.XXXXXX")
sed '/^MV_GARAGE_IMAGE=/d' "$PROD/.env" > "$ENV_TMP"
printf 'MV_GARAGE_IMAGE=%s\n' "$EXPECTED_IMAGE" >> "$ENV_TMP"
chmod 600 "$ENV_TMP"
mv -f "$ENV_TMP" "$PROD/.env"
SWITCH_STARTED=0

echo ""
echo "PROD SERVICE SYNC: PASS"
echo "PROD image: $EXPECTED_IMAGE"
echo "Public health: HTTP 200; protected service catalog/sync: HTTP 401."
echo "PROD backup: $BACKUP"
echo "DEV backend unchanged: $(image_of mv-garage-api-dev)"
echo "Main deployed-commit / migration approval not changed by this one-off promotion."
