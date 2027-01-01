#!/usr/bin/env bash
# Activates an uploaded release. setup-server.sh installs this file as the root-owned
# /usr/local/sbin/foodike-activate, which the `deploy` user may run with sudo and nothing else.
# The deploy workflow uploads ~/foodike-deploy/foodike-<sha>.jar and then runs:
#   sudo /usr/local/sbin/foodike-activate <git-sha>
# It moves the jar into /opt/foodike/releases, points /opt/foodike/app.jar at it, restarts the
# service and rolls back if the new release doesn't pass its readiness check.
set -euo pipefail

SHA="${1:?usage: foodike-activate <git-sha>}"
[[ "$SHA" =~ ^[0-9a-f]{7,40}$ ]] || { echo "Not a git sha: $SHA" >&2; exit 2; }
DEPLOY_HOME="$(getent passwd "${SUDO_USER:-deploy}" | cut -d: -f6)"
UPLOADED="$DEPLOY_HOME/foodike-deploy/foodike-${SHA}.jar"
APP_DIR=/opt/foodike
RELEASES="$APP_DIR/releases"
RELEASE="$RELEASES/foodike-${SHA}.jar"
LINK="$APP_DIR/app.jar"
KEEP=5

[ -f "$UPLOADED" ] || { echo "No uploaded jar at $UPLOADED" >&2; exit 1; }
install -o root -g foodike -m 0644 "$UPLOADED" "$RELEASE"
rm -f "$UPLOADED"

PREVIOUS="$(readlink -f "$LINK" 2>/dev/null || true)"

activate() {
  # Tag Sentry events with the running release (read by the unit as an optional EnvironmentFile).
  local sha; sha="$(basename "$1" .jar)"; sha="${sha#foodike-}"
  printf 'SENTRY_RELEASE=%s\n' "$sha" > /etc/foodike/release.env
  chmod 0644 /etc/foodike/release.env
  ln -sfn "$1" "$LINK.next"
  mv -Tf "$LINK.next" "$LINK"
  systemctl restart foodike
}

healthy() {
  for _ in $(seq 1 45); do
    if curl -fsS --max-time 3 http://127.0.0.1:8080/ready >/dev/null 2>&1; then return 0; fi
    sleep 2
  done
  return 1
}

echo "Activating $RELEASE"
activate "$RELEASE"
if healthy; then
  echo "foodike $SHA is up"
else
  echo "foodike $SHA failed its readiness check; recent logs:" >&2
  journalctl -u foodike -n 60 --no-pager >&2 || true
  if [ -n "$PREVIOUS" ] && [ -f "$PREVIOUS" ] && [ "$PREVIOUS" != "$RELEASE" ]; then
    echo "Rolling back to $PREVIOUS" >&2
    activate "$PREVIOUS"
    healthy && echo "Rollback is up" >&2 || echo "Rollback is not healthy either" >&2
  fi
  exit 1
fi

# Keep the newest $KEEP releases (and whatever is live).
ls -1t "$RELEASES"/foodike-*.jar 2>/dev/null | tail -n +$((KEEP + 1)) | while read -r old; do
  [ "$old" = "$(readlink -f "$LINK")" ] || rm -f "$old"
done
