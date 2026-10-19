#!/usr/bin/env bash
# Installs a dedicated unprivileged GitHub Actions runner. Does not deploy PROD.
set -Eeuo pipefail
[[ $(id -u) -eq 0 ]] || { echo "Run with sudo" >&2; exit 1; }
[[ $(uname -s) == Linux && $(uname -m) == x86_64 ]] || { echo "Only Linux x86_64 supported" >&2; exit 1; }
for bin in curl tar python3 runuser systemctl; do command -v "$bin" >/dev/null || { echo "Missing $bin" >&2; exit 1; }; done
RUNNER_USER=mvgactions
RUNNER_HOME=/opt/mvserver/github-runner
REPO_URL=https://github.com/Michal00CZ/MV-garage
if [[ -e "$RUNNER_HOME/.runner" ]]; then
  echo "Runner is already configured. Check Settings > Actions > Runners."; exit 0
fi
if ! id "$RUNNER_USER" >/dev/null 2>&1; then
  useradd --system --create-home --shell /bin/bash "$RUNNER_USER"
fi
install -d -m 750 -o "$RUNNER_USER" -g "$RUNNER_USER" "$RUNNER_HOME"
# The previous attempt may have extracted the runner but failed before registration.
# Install the official runner runtime dependencies before prompting for a token.
if [[ -x "$RUNNER_HOME/bin/installdependencies.sh" ]]; then
  "$RUNNER_HOME/bin/installdependencies.sh"
else
  echo "Runner archive is not yet extracted; dependency check follows extraction."
fi
if [[ ! -x "$RUNNER_HOME/config.sh" ]]; then
  metadata=$(curl -fsSL --retry 3 --connect-timeout 15 --max-time 45 \
    -H 'Accept: application/vnd.github+json' \
    'https://api.github.com/repos/actions/runner/releases/latest')
  url=$(printf '%s' "$metadata" | python3 -c '
import json,sys
assets=json.load(sys.stdin)["assets"]
a=next((x for x in assets if x["name"].startswith("actions-runner-linux-x64-") and x["name"].endswith(".tar.gz")),None)
if not a: raise SystemExit("Linux x64 runner asset missing")
print(a["browser_download_url"])
')
  echo "Downloading runner from official GitHub release."
  curl -fsSL --retry 3 --connect-timeout 15 --max-time 600 "$url" -o "$RUNNER_HOME/actions-runner.tar.gz"
  tar -xzf "$RUNNER_HOME/actions-runner.tar.gz" -C "$RUNNER_HOME"
  rm "$RUNNER_HOME/actions-runner.tar.gz"
  "$RUNNER_HOME/bin/installdependencies.sh"
fi
chown -R "$RUNNER_USER:$RUNNER_USER" "$RUNNER_HOME"
cd "$RUNNER_HOME"
echo "Open $REPO_URL/settings/actions/runners/new and select Linux / x64."
echo "Copy ONLY the short-lived registration token from the ./config.sh --token command."
read -rs -p "GitHub registration token (input hidden): " REG_TOKEN
echo
[[ -n "$REG_TOKEN" ]] || { echo "No token"; exit 1; }
runuser -u "$RUNNER_USER" -- ./config.sh --unattended \
  --url "$REPO_URL" --token "$REG_TOKEN" \
  --name "mv-garage-$(hostname -s)" --labels "mv-garage" \
  --work "_work" --replace
unset REG_TOKEN
./svc.sh install "$RUNNER_USER"
./svc.sh start
echo "Runner service installed. Check $REPO_URL/settings/actions/runners"
