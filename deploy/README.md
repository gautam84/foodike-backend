# Deploying Foodike

Production runs on a single Ubuntu VPS without Docker:

```
client ──HTTPS──▶ Caddy (TLS, /media from disk) ──▶ java -jar /opt/foodike/app.jar (systemd "foodike", :8080)
                                                      ├── PostgreSQL (localhost:5432, db "foodike")
                                                      └── Redis (localhost:6379; optional)
```

GitHub Actions builds and tests the fat JAR, then copies it over SSH and restarts the service. Nothing is compiled on the server, which has 1 GB of RAM.

| File | Purpose |
|---|---|
| `setup-server.sh` | One-time server preparation; safe to re-run |
| `foodike.service` | systemd unit (`-Xmx384m`, hardened) |
| `foodike.env.example` | Every setting, with comments. It becomes `/etc/foodike/foodike.env` |
| `Caddyfile` | Site block: reverse proxy, `/media` file serving, `/metrics` blocked |
| `remote-deploy.sh` | Installed as `/usr/local/sbin/foodike-activate`; CI runs it to activate a release, health-check it and roll back on failure |

## 1. Prepare the server (once)

```bash
scp -r deploy ubuntu@<server>:~/foodike-deploy
ssh ubuntu@<server> 'sudo bash ~/foodike-deploy/setup-server.sh'
```

The script installs Java 17, PostgreSQL and Redis. It creates the `foodike` user, database and folders, and writes `/etc/foodike/foodike.env` with a generated DB password and JWT secret. It also installs the systemd unit and a nightly `pg_dump`, and imports the Caddy site. It never overwrites an existing env file or Caddy site block.

Then edit the env file. At minimum, add yourself as an admin:

```bash
sudo nano /etc/foodike/foodike.env        # ADMIN_PHONES=+91XXXXXXXXXX
```

**An existing database from an older build:** older builds created tables with `SchemaUtils` at startup. Flyway adopts such a database as version 1 ("baseline") and applies later migrations on top. This is only correct if the database already matches `V1__baseline.sql`. If it holds only test data, the clean option is to recreate it before the first deploy:

```bash
sudo systemctl stop foodike
sudo -u postgres dropdb foodike && sudo -u postgres createdb -O foodike foodike
```

## 2. Connect GitHub Actions (once)

CI logs in as a dedicated `deploy` user. That user can write only to its own home folder and may run exactly one command as root: `/usr/local/sbin/foodike-activate`, which is `remote-deploy.sh` installed root-owned by the setup script. A leaked deploy key therefore can't give anyone root on the server. Create a key used only for this, then re-run the setup script with it:

```bash
ssh-keygen -t ed25519 -N '' -C foodike-github-deploy -f foodike_deploy
scp -r deploy ubuntu@<server>:~/foodike-setup
ssh ubuntu@<server> "sudo DEPLOY_PUBKEY='$(cat foodike_deploy.pub)' bash ~/foodike-setup/setup-server.sh"
ssh-keyscan <server>                       # output goes in DEPLOY_KNOWN_HOSTS
```

In GitHub, go to **Settings → Secrets and variables → Actions** and add:

| Secret | Value |
|---|---|
| `DEPLOY_HOST` | server IP or hostname |
| `DEPLOY_USER` | `deploy` |
| `DEPLOY_SSH_KEY` | contents of `foodike_deploy` (the private key); delete your local copy afterwards |
| `DEPLOY_KNOWN_HOSTS` | output of `ssh-keyscan <server>`; check the fingerprints against `ssh-keygen -lf /etc/ssh/ssh_host_*_key.pub` on the server |

**If you change `remote-deploy.sh`:** the server runs its root-owned copy, so re-run `setup-server.sh` to install the new version. CI can't replace that copy.

Optionally, add a repository **variable** `PUBLIC_URL` if the site isn't `https://foodike.gautamhz.com`.

## 3. Ship

Every push to `main` runs `.github/workflows/deploy.yml`: test, build `foodike.jar`, upload, activate, and check `/health` over HTTPS. You can also start it by hand from the Actions tab. Pull requests and other branches run `ci.yml`, which only tests. If the new release fails its readiness check, `remote-deploy.sh` switches the symlink back to the previous release and restarts it.

## Turning on real providers

Each provider defaults to a safe development mode. In production the app logs a warning for every provider still in that mode. Change `/etc/foodike/foodike.env`, then run `sudo systemctl restart foodike`.

| Feature | Settings | Where to get them |
|---|---|---|
| OTP SMS | `OTP_PROVIDER=twilio`, `TWILIO_ACCOUNT_SID`, `TWILIO_AUTH_TOKEN`, `TWILIO_FROM_NUMBER` | Twilio console |
| Google sign-in | `AUTH_SSO_GOOGLE_MODE=live`, `GOOGLE_OAUTH_CLIENT_ID` | Google Cloud console → Credentials |
| Payments | `PAYMENTS_RAZORPAY_MODE=live`, `RAZORPAY_KEY_ID`, `RAZORPAY_KEY_SECRET` | Razorpay dashboard → API keys (test keys first) |
| Push | `PUSH_PROVIDER=fcm`, `FIREBASE_PROJECT_ID`; service account JSON at `/etc/foodike/firebase.json` (`root:foodike`, `0640`) | Firebase console → Project settings → Service accounts → Generate key |
| Error reporting | `SENTRY_DSN` (the release tag is set automatically on each deploy) | sentry.io → Project settings → Client Keys (free tier is enough) |
| Images in a bucket | `STORAGE_PROVIDER=s3`, `S3_ENDPOINT`, `S3_REGION`, `S3_BUCKET`, `S3_ACCESS_KEY`, `S3_SECRET_KEY`, `STORAGE_PUBLIC_BASE_URL` | AWS / Oracle Object Storage (Customer Secret Keys) / Cloudflare R2 |

## Operations

```bash
journalctl -u foodike -f                              # logs
curl -s http://127.0.0.1:8080/ready                   # database + redis status
curl -s http://127.0.0.1:8080/metrics | head          # Prometheus metrics (local only)
ls -lt /opt/foodike/releases                          # last 5 releases
sudo ln -sfn /opt/foodike/releases/foodike-<sha>.jar /opt/foodike/app.jar && sudo systemctl restart foodike   # manual rollback
ls /var/backups/foodike                               # nightly database dumps (7 kept)
sudo -u postgres pg_restore -c -d foodike /var/backups/foodike/foodike-YYYY-MM-DD.dump                       # restore
```

Oracle Cloud filters traffic in two places: the VCN security list and the instance's iptables. Ports 80 and 443 must be open in both for Caddy to obtain certificates and serve HTTPS.
