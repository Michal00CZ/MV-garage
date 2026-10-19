#!/usr/bin/env bash
# One-time privilege bootstrap. Installs only a root-owned, fixed DEV release command.
set -Eeuo pipefail
[[ $(id -u) == 0 ]] || { echo "Use sudo"; exit 1; }
REPO=/opt/mvserver/mv-garage
[[ -f "$REPO/deploy/runner-dev-release.sh" ]] || exit 1
id mvgactions >/dev/null
bash -n "$REPO/deploy/runner-dev-release.sh"
install -o root -g root -m 700 "$REPO/deploy/runner-dev-release.sh" /usr/local/sbin/mv-garage-dev-release
cat >/etc/sudoers.d/mv-garage-dev-runner <<'RULE'
mvgactions ALL=(root) NOPASSWD: /usr/local/sbin/mv-garage-dev-release
RULE
chmod 440 /etc/sudoers.d/mv-garage-dev-runner
visudo -cf /etc/sudoers.d/mv-garage-dev-runner
echo "DEV-only GitHub runner delegation installed."
