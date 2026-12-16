#!/usr/bin/env bash
set -Eeuo pipefail
REPO=/opt/mvserver/mv-garage
STACK=/opt/mvserver/mv-garage-api
STATE="$STACK/deployed-commit"
APPROVED="$STACK/approved-migrations-tree"
LOCK=/run/lock/mv-garage-deploy.lock
HEALTH=http://10.10.10.10:8080/health

exec 9>"$LOCK"
flock -n 9 || { echo "Deployment already running"; exit 0; }
git_repo() { /usr/sbin/runuser -u mvadmin -- /usr/bin/git -C "$REPO" "$@"; }
die() { echo "ERROR: $*" >&2; exit 1; }
[[ $(id -u) -eq 0 ]] || die "Run as root through systemd."
[[ -s "$APPROVED" ]] || die "Missing migration approval. No deployment."
COMMIT=$(git_repo rev-parse HEAD)
PREVIOUS=$(cat "$STATE" 2>/dev/null || true)
[[ "$(git_repo branch --show-current)" == main ]] || die "Not on main"
git_repo diff --quiet && git_repo diff --cached --quiet || die "Dirty checkout"
[[ "$COMMIT" == "$(git_repo rev-parse origin/main)" ]] || die "Checkout is not synchronized to origin/main"
CURRENT_TREE=$(git_repo rev-parse "$COMMIT:database/migrations")
APPROVED_TREE=$(cat "$APPROVED")
[[ "$CURRENT_TREE" == "$APPROVED_TREE" ]] || die "Database migrations not approved. Apply and verify manually; then run mv-garage-release approve-migrations."
OLD_IMAGE=$(/usr/bin/docker inspect --format '{{.Config.Image}}' mv-garage-api-dev 2>/dev/null || true)
IMAGE_SHA=${OLD_IMAGE#mv-garage-api:}
# Trust the actual running image, not a possibly stale bookkeeping file.
if [[ "$IMAGE_SHA" =~ ^[0-9a-f]{40}$ ]] &&
   git_repo cat-file -e "$IMAGE_SHA^{commit}" &&
   git_repo diff --quiet "$IMAGE_SHA" "$COMMIT" -- backend/app/ backend/requirements.txt &&
   curl -fsS --max-time 4 "$HEALTH" | grep -q '"status":"ok"'; then
  NEW_IMAGE="$OLD_IMAGE"
else
  NEW_IMAGE="mv-garage-api:$COMMIT"
fi
echo "Building or reusing: $NEW_IMAGE"
if [[ "$NEW_IMAGE" != "$OLD_IMAGE" ]]; then
BUILD_DIR=$(mktemp -d /tmp/mv-garage-release.XXXXXX)
trap 'rm -rf "$BUILD_DIR"' EXIT
git_repo archive "$COMMIT" | tar -x -C "$BUILD_DIR"
/usr/bin/docker build -f "$STACK/Dockerfile" -t "$NEW_IMAGE" "$BUILD_DIR"
/usr/bin/docker run --rm --network none --entrypoint python "$NEW_IMAGE" -m compileall -q /app/app
fi
echo "Deploying: $NEW_IMAGE"
cd "$STACK"
export MV_GARAGE_IMAGE="$NEW_IMAGE"
SERVICE=$(/usr/bin/docker inspect -f '{{index .Config.Labels "com.docker.compose.service"}}' mv-garage-api-dev)
[[ -n "$SERVICE" && "$SERVICE" != "<no value>" ]] || die "Unknown DEV Compose service"
/usr/bin/docker compose up -d --no-build --no-deps "$SERVICE"
SUCCESS=0
for i in $(seq 1 30); do
  RUNNING_IMAGE=$(/usr/bin/docker inspect --format '{{.Config.Image}}' mv-garage-api-dev 2>/dev/null || true)
  RUNNING=$(/usr/bin/docker inspect --format '{{.State.Running}}' mv-garage-api-dev 2>/dev/null || true)
  if [[ "$RUNNING_IMAGE" == "$NEW_IMAGE" && "$RUNNING" == "true" ]] &&
      curl -fsS --max-time 2 "$HEALTH" 2>/dev/null | grep -q '"status":"ok"'; then
    SUCCESS=1
    break
  fi
  sleep 2
done
if [[ "$SUCCESS" != 1 ]]; then
  echo "ERROR: health check failed; attempting rollback" >&2
  if [[ -n "$OLD_IMAGE" ]] && /usr/bin/docker image inspect "$OLD_IMAGE" >/dev/null 2>&1; then
    MV_GARAGE_IMAGE="$OLD_IMAGE" /usr/bin/docker compose up -d --no-build --no-deps "$SERVICE" || true
  fi
  exit 1
fi
# Atomically update the environment-persisted image only after health passes.
export NEW_IMAGE
python3 - <<'PY'
import os
from pathlib import Path
p=Path("/opt/mvserver/mv-garage-api/.env")
lines=[s for s in p.read_text().splitlines() if not s.startswith("MV_GARAGE_IMAGE=")]
lines.append("MV_GARAGE_IMAGE="+os.environ["NEW_IMAGE"])
tmp=p.with_name(".env.deploy-tmp")
tmp.write_text("\n".join(lines)+"\n")
tmp.chmod(0o600)
tmp.replace(p)
PY
printf '%s\n' "$COMMIT" > "$STATE"
echo "Deployment successful: $COMMIT"
