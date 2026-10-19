#!/usr/bin/env bash
set -Eeuo pipefail
[[ $(id -u) == 0 ]] || { echo "Run with sudo"; exit 1; }
id mvgactions >/dev/null
REPO=/opt/mvserver/mv-garage
bash -n "$REPO/deploy/runner-prod-release.sh"
install -o root -g root -m 700 "$REPO/deploy/runner-prod-release.sh" /usr/local/sbin/mv-garage-prod-release
cat >/etc/sudoers.d/mv-garage-prod-runner <<'RULE'
mvgactions ALL=(root) NOPASSWD: /usr/local/sbin/mv-garage-prod-release
RULE
chmod 440 /etc/sudoers.d/mv-garage-prod-runner
visudo -cf /etc/sudoers.d/mv-garage-prod-runner
echo "Installed scoped PROD deployment command."
