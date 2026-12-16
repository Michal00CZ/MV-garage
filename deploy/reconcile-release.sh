#!/usr/bin/env bash
# One-time reconciliation of verified running images; no container restart or SQL mutation.
set -Eeuo pipefail
umask 077
[[ $(id -u) == 0 && $(hostname -s) == mv-docker-01 ]] || exit 1
REPO=/opt/mvserver/mv-garage
DEV=/opt/mvserver/mv-garage-api
PROD=/opt/mvserver/mv-garage-api-prod
git_repo() { /usr/sbin/runuser -u mvadmin -- /usr/bin/git -C "$REPO" "$@"; }
die() { echo "ERROR: $*" >&2; exit 1; }
exec 9>/run/lock/mv-garage-dev-release.lock
flock -n 9 || die "DEV release running"
exec 8>/run/lock/mv-garage-prod-release.lock
flock -n 8 || die "PROD release running"
exec 7>/run/lock/mv-garage-deploy.lock
flock -n 7 || die "DEV deploy running"
[[ "$(git_repo branch --show-current)" == main ]] || die "Not main"
git_repo diff --quiet && git_repo diff --cached --quiet || die "Dirty checkout"
HEAD=$(git_repo rev-parse HEAD)
[[ "$HEAD" == "$(git_repo rev-parse origin/main)" ]] || die "Not current main"
TREE=$(git_repo rev-parse HEAD:database/migrations)
EXPECTED_TREE=$(git_repo rev-parse 5d514fd50ec224104a86294d023d66834ceb7798:database/migrations)
[[ "$TREE" == "$EXPECTED_TREE" ]] || die "Unexpected migration change"
for env in dev prod; do
  container=mv-garage-api-$env
  image=$(docker inspect -f '{{.Config.Image}}' "$container")
  sha=${image#mv-garage-api:}
  [[ "$sha" =~ ^[0-9a-f]{40}$ ]] || die "Unpinned $env image"
  git_repo diff --quiet "$sha" "$HEAD" -- backend/app/ backend/requirements.txt || die "$env backend differs from main"
  db=mv_garage_$env
  role=mv_garage_api
  [[ "$env" != prod ]] || role=mv_garage_prod_api
  result=$(docker exec mv-postgres-dev psql -XAt -v ON_ERROR_STOP=1 -U mvpostgres -d "$db" -c "SELECT
    to_regclass('public.vehicle_local_origins') IS NOT NULL AND
    to_regclass('public.vehicle_energy_sources') IS NOT NULL AND
    to_regclass('public.service_custom_actions') IS NOT NULL AND
    to_regclass('public.service_record_actions') IS NOT NULL AND
    to_regclass('public.service_record_action_parts') IS NOT NULL AND
    has_table_privilege('$role','public.vehicle_local_origins','SELECT') AND has_table_privilege('$role','public.vehicle_local_origins','INSERT') AND
    has_table_privilege('$role','public.vehicle_energy_sources','SELECT') AND has_table_privilege('$role','public.vehicle_energy_sources','INSERT') AND has_table_privilege('$role','public.vehicle_energy_sources','UPDATE') AND
    has_table_privilege('$role','public.fuel_entries','SELECT') AND has_table_privilege('$role','public.fuel_entries','INSERT') AND
    has_table_privilege('$role','public.vehicles','SELECT') AND has_table_privilege('$role','public.vehicles','UPDATE') AND
    has_table_privilege('$role','public.fuel_receipts','SELECT') AND has_table_privilege('$role','public.fuel_receipts','INSERT') AND has_table_privilege('$role','public.fuel_receipts','UPDATE') AND
    has_table_privilege('$role','public.service_custom_actions','SELECT') AND has_table_privilege('$role','public.service_custom_actions','INSERT') AND has_table_privilege('$role','public.service_custom_actions','UPDATE') AND
    has_table_privilege('$role','public.service_records','SELECT') AND has_table_privilege('$role','public.service_records','INSERT') AND
    has_table_privilege('$role','public.service_record_actions','SELECT') AND has_table_privilege('$role','public.service_record_actions','INSERT') AND
    has_table_privilege('$role','public.service_record_action_parts','SELECT') AND has_table_privilege('$role','public.service_record_action_parts','INSERT') AND
    EXISTS(SELECT 1 FROM information_schema.columns WHERE table_schema='public' AND table_name='vehicles' AND column_name='engine' AND is_nullable='NO') AND
    EXISTS(SELECT 1 FROM pg_trigger WHERE tgrelid='public.service_record_actions'::regclass AND tgname='guard_service_actions_workshop' AND NOT tgisinternal) AND
    EXISTS(SELECT 1 FROM pg_trigger WHERE tgrelid='public.service_record_action_parts'::regclass AND tgname='guard_service_parts_workshop' AND NOT tgisinternal)")
  [[ "$result" == t ]] || die "$env schema/privileges"
  docker exec "$container" python -c "from app.main import app; routes={(r.path,m) for r in app.routes for m in (r.methods or set())}; assert {('/vehicles/{vehicle_id}/metadata','POST'),('/service/sync','POST'),('/service/catalog','GET')} <= routes"
  url=http://10.10.10.10:8080
  [[ "$env" != prod ]] || url=https://mvgarage-api.mvsoftware.cz
  curl -fsS --max-time 10 "$url/health" | grep -q '"status":"ok"' || die "$env health"
  for path in vehicles service/catalog service/sync; do
    [[ "$(curl -sS --max-time 10 -o /dev/null -w '%{http_code}' "$url/$path")" == 401 ]] || die "$env $path auth"
  done
  echo "$env verified: $image"
done
for stack in "$DEV" "$PROD"; do
  container=mv-garage-api-dev
  [[ "$stack" != "$PROD" ]] || container=mv-garage-api-prod
  image=$(docker inspect -f '{{.Config.Image}}' "$container")
  tmp=$(mktemp "$stack/.env.reconcile.XXXXXX")
  sed '/^MV_GARAGE_IMAGE=/d' "$stack/.env" > "$tmp"
  printf 'MV_GARAGE_IMAGE=%s\n' "$image" >> "$tmp"
  mv -f "$tmp" "$stack/.env"
  for pair in "deployed-commit:$HEAD" "approved-migrations-tree:$TREE"; do
    name=${pair%%:*}; value=${pair#*:}
    printf '%s\n' "$value" > "$stack/$name.tmp"
    mv -f "$stack/$name.tmp" "$stack/$name"
  done
done
bash "$REPO/deploy/install.sh"
bash "$REPO/deploy/install-runner-dev-permissions.sh"
bash "$REPO/deploy/install-runner-prod-permissions.sh"
# The Git-sync timer stays active. Disable the old independent deployment
# timer so only the checked GitHub release workflow starts the deploy service.
if systemctl cat mv-garage-deploy.timer >/dev/null 2>&1; then
  systemctl disable --now mv-garage-deploy.timer
fi
echo "RELEASE RECONCILIATION: PASS ($HEAD)"
