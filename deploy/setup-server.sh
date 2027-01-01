#!/usr/bin/env bash
# One-time (and safe to re-run) preparation of an Ubuntu server for Foodike, without Docker.
# Copy the deploy/ folder to the server and run:  sudo bash setup-server.sh
#
# Installs Java 17, PostgreSQL and Redis; creates the foodike user, database and directories;
# writes /etc/foodike/foodike.env with generated secrets (only if it doesn't exist); installs the
# systemd unit; and wires the Caddy site. It never overwrites an existing env file or Caddy site.
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
DOMAIN="${DOMAIN:-foodike.gautamhz.com}"
ENV_FILE=/etc/foodike/foodike.env

[ "$(id -u)" -eq 0 ] || { echo "Run with sudo" >&2; exit 1; }

echo "==> Packages"
export DEBIAN_FRONTEND=noninteractive
apt-get update -qq
apt-get install -y -qq openjdk-17-jre-headless postgresql redis-server curl openssl >/dev/null
systemctl enable --now postgresql redis-server >/dev/null

echo "==> User and directories"
id foodike >/dev/null 2>&1 || useradd --system --home-dir /opt/foodike --shell /usr/sbin/nologin foodike
install -d -o root -g foodike -m 0755 /opt/foodike /opt/foodike/releases
install -d -o foodike -g foodike -m 0755 /var/lib/foodike /var/lib/foodike/uploads
install -d -o root -g foodike -m 0750 /etc/foodike

echo "==> PostgreSQL role and database"
DB_PASSWORD=""
if ! sudo -u postgres psql -tAc "SELECT 1 FROM pg_roles WHERE rolname='foodike'" | grep -q 1; then
  DB_PASSWORD="$(openssl rand -hex 24)"
  sudo -u postgres psql -q -c "CREATE ROLE foodike LOGIN PASSWORD '${DB_PASSWORD}'"
fi
if ! sudo -u postgres psql -tAc "SELECT 1 FROM pg_database WHERE datname='foodike'" | grep -q 1; then
  sudo -u postgres createdb -O foodike foodike
fi

echo "==> Environment file"
if [ ! -f "$ENV_FILE" ]; then
  if [ -z "$DB_PASSWORD" ]; then
    DB_PASSWORD="$(openssl rand -hex 24)"
    sudo -u postgres psql -q -c "ALTER ROLE foodike PASSWORD '${DB_PASSWORD}'"
  fi
  sed -e "s|^DB_PASSWORD=.*|DB_PASSWORD=${DB_PASSWORD}|" \
      -e "s|^JWT_SECRET=.*|JWT_SECRET=$(openssl rand -hex 32)|" \
      -e "s|https://foodike.gautamhz.com/media|https://${DOMAIN}/media|" \
      "$HERE/foodike.env.example" > "$ENV_FILE"
  chown root:foodike "$ENV_FILE"
  chmod 0640 "$ENV_FILE"
  echo "    wrote $ENV_FILE (edit it to add ADMIN_PHONES and provider keys)"
else
  echo "    $ENV_FILE exists; left unchanged"
fi

echo "==> systemd unit"
install -o root -g root -m 0644 "$HERE/foodike.service" /etc/systemd/system/foodike.service
systemctl daemon-reload
systemctl enable foodike >/dev/null
if [ -e /opt/foodike/app.jar ]; then
  systemctl restart foodike
else
  echo "    no release yet; the first deploy will start the service"
fi

echo "==> Deploy user (used by GitHub Actions)"
# Can upload to its home and run exactly one command as root: the activation script.
id deploy >/dev/null 2>&1 || useradd --create-home --shell /bin/bash deploy
install -o root -g root -m 0755 "$HERE/remote-deploy.sh" /usr/local/sbin/foodike-activate
printf 'deploy ALL=(root) NOPASSWD: /usr/local/sbin/foodike-activate\n' > /etc/sudoers.d/foodike-deploy
chmod 0440 /etc/sudoers.d/foodike-deploy
visudo -cf /etc/sudoers.d/foodike-deploy >/dev/null
install -d -o deploy -g deploy -m 0700 /home/deploy/.ssh
touch /home/deploy/.ssh/authorized_keys
chown deploy:deploy /home/deploy/.ssh/authorized_keys
chmod 0600 /home/deploy/.ssh/authorized_keys
if [ -n "${DEPLOY_PUBKEY:-}" ] && ! grep -qF "$DEPLOY_PUBKEY" /home/deploy/.ssh/authorized_keys; then
  printf '%s\n' "$DEPLOY_PUBKEY" >> /home/deploy/.ssh/authorized_keys
  echo "    added deploy key"
fi

echo "==> Nightly database backup"
install -d -o postgres -g postgres -m 0750 /var/backups/foodike
cat > /etc/cron.daily/foodike-backup <<'CRON'
#!/bin/sh
# Keeps 7 daily compressed dumps of the foodike database in /var/backups/foodike.
set -e
cd /var/backups/foodike
sudo -u postgres pg_dump -Fc foodike > "foodike-$(date +%F).dump"
ls -1t foodike-*.dump | tail -n +8 | xargs -r rm -f
CRON
chmod 0755 /etc/cron.daily/foodike-backup

echo "==> Caddy"
if command -v caddy >/dev/null 2>&1; then
  sed "s|foodike.gautamhz.com|${DOMAIN}|" "$HERE/Caddyfile" > /etc/caddy/foodike.caddy
  if grep -q "import /etc/caddy/foodike.caddy" /etc/caddy/Caddyfile; then
    echo "    site already imported"
  elif grep -q "^${DOMAIN}" /etc/caddy/Caddyfile; then
    echo "    /etc/caddy/Caddyfile already has a ${DOMAIN} block. Replace it with:"
    echo "        import /etc/caddy/foodike.caddy"
    echo "    then: sudo systemctl reload caddy"
  else
    cp /etc/caddy/Caddyfile "/etc/caddy/Caddyfile.bak.$(date +%s)"
    printf '\nimport /etc/caddy/foodike.caddy\n' >> /etc/caddy/Caddyfile
    caddy validate --config /etc/caddy/Caddyfile --adapter caddyfile >/dev/null && systemctl reload caddy
    echo "    imported /etc/caddy/foodike.caddy"
  fi
else
  echo "    Caddy is not installed: https://caddyserver.com/docs/install#debian-ubuntu-raspbian"
fi

echo
echo "Done. Next:"
echo "  1. Edit $ENV_FILE (ADMIN_PHONES, Twilio/Razorpay/Google/Firebase keys when ready)."
echo "  2. Push to main (or run the Deploy workflow) to ship the first release."
echo "  3. Check: curl -s http://127.0.0.1:8080/ready && journalctl -u foodike -f"
