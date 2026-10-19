#!/usr/bin/env bash
set -Eeuo pipefail
[[ $(id -u) -eq 0 ]] || { echo 'Run with sudo' >&2; exit 1; }
REPO=/opt/mvserver/mv-garage
STACK=/opt/mvserver/mv-garage-api
[[ -f "$STACK/.env" && -s "$STACK/deployed-commit" ]] || { echo 'Existing server installation not found' >&2; exit 1; }
[[ -s "$STACK/approved-migrations-tree" ]] || { echo 'Migration approval missing: refusing install' >&2; exit 1; }
if ! /usr/sbin/runuser -u mvadmin -- /usr/bin/git -C "$REPO" rev-parse --is-inside-work-tree >/dev/null; then
  echo 'Cannot access repository as mvadmin' >&2; exit 1
fi
if ! /usr/sbin/runuser -u mvadmin -- /usr/bin/git -C "$REPO" diff --quiet -- deploy/; then
  echo 'Uncommitted changes in deploy/; refusing install' >&2; exit 1
fi
bash -n "$REPO/deploy/mv-garage-deploy.sh"
bash -n "$REPO/deploy/mv-garage-release"
install -o root -g root -m 700 "$REPO/deploy/mv-garage-deploy.sh" /usr/local/sbin/mv-garage-deploy.sh
install -o root -g root -m 755 "$REPO/deploy/mv-garage-release" /usr/local/sbin/mv-garage-release
mkdir -p /etc/systemd/system/mv-garage-deploy.service.d
cat > /etc/systemd/system/mv-garage-deploy.service.d/30-managed.conf <<'EOF'
[Service]
User=root
Group=root
ExecStart=
ExecStart=/usr/local/sbin/mv-garage-deploy.sh
EOF
systemctl daemon-reload
echo 'Installed. Check with: sudo mv-garage-release status'
