# Deploying Quick Commerce

How Quick Commerce runs in production on one Linux server: the setup in `deploy/`, the first deploy, releases,
backups and restores. For running everything on a laptop, see [local-setup.md](local-setup.md).

## What runs where

One server runs everything in Docker, from the images CI built, tested and pushed to GitHub Container Registry. Only
Caddy is reachable from outside.

```
                       Internet (80, 443)
                              |
                            Caddy ─────────── HTTPS certificates from Let's Encrypt
          api.<domain>        |                         grafana.<domain>
     ┌────────────────────────┤                                │
     │                        │                             Grafana
quick-commerce-server   search-server*                         │
                        tracking-server*              Prometheus ── Alertmanager ── email
     │                        │                                │
     ├── Postgres ── WAL-G ───┼──── object storage (backups)  node-exporter
     ├── Redis                │
     ├── Kafka                │
     └── Elasticsearch ───────┘          * only in the three-server layout
```

| Container | What it is for | Kept on disk |
| --- | --- | --- |
| caddy | HTTPS for the two host names, HTTP to HTTPS redirect, routes API paths to the servers | certificates |
| quick-commerce-server | the app (all of it, or all but search and tracking) | nothing |
| search-server, tracking-server | search and tracking, in the three-server layout | nothing |
| postgres | Postgres 16 with WAL-G; the only data that is backed up | the database |
| redis | session status and rate limit counters, rebuilt by the servers | nothing |
| kafka | events between the modules; rebuilt from the outbox after a restore | the event log |
| elasticsearch | the product search index; rebuilt from Postgres when missing | the index |
| prometheus, alertmanager, grafana, node-exporter | metrics, alerts by email, dashboards, host metrics | 30 days of metrics |

`deploy/compose.yaml` differs from the root `compose.yaml` (a laptop) in these ways: images are pulled by tag and
never built on the server; only Caddy publishes ports; Postgres, Redis and Elasticsearch need passwords; the servers
log in to Postgres as `quick_commerce`, which owns the database but is not a superuser; mail goes to a real SMTP
server; and every container's log is capped (5 files of 50 MB).

## The server

| | |
| --- | --- |
| Size | 4 vCPU, 16 GB memory, 100 GB SSD. The containers' memory limits add up to about 11 GB in the three-server layout, plus a second server container for a minute during each deploy. The load tests in `load-tests/` reached about 800 requests a second on 4 vCPU. |
| System | Ubuntu 24.04 LTS, with `unattended-upgrades` for security updates |
| Docker | Docker Engine 27 or later with the compose plugin, from Docker's own apt repository |
| Firewall | in: 22/tcp from your own address only, 80/tcp, 443/tcp, 443/udp (HTTP/3); everything else closed |
| SSH | keys only (`PasswordAuthentication no`), no root login |

Elasticsearch needs more memory map areas than Linux allows by default:

```shell
echo 'vm.max_map_count=262144' | sudo tee /etc/sysctl.d/90-elasticsearch.conf
sudo sysctl --system
```

One server means one place to fail: if it goes down, the API is down until it is back or replaced, and a replaced
server comes back from the backups (see "Restore the database"). Running the stateful services on managed offerings
(a managed Postgres with its own replicas and backups, a managed Kafka) and two or more app servers behind a load
balancer removes that; the containers and settings stay the same.

### DNS

Two A (and AAAA, if the server has IPv6) records pointing at the server, for example:

| Name | Used for |
| --- | --- |
| `api.quickcommerce.binaydungdung.example` | the API (`API_DOMAIN`) |
| `grafana.quickcommerce.binaydungdung.example` | dashboards (`GRAFANA_DOMAIN`) |

Caddy asks Let's Encrypt for a certificate for each name when it first starts, so the records must point at the
server and ports 80 and 443 must be open before the first deploy.

### Backup storage

The backups go to an S3 bucket used for nothing else: AWS S3, or any S3-compatible store (Cloudflare R2, Backblaze
B2, MinIO) with `AWS_ENDPOINT` set. Keep it away from the server, so one mistake or one compromised account can't take
both: another cloud account or provider is best, another region at least.

- Versioning on, with a lifecycle rule that deletes old versions after 30 days. WAL-G deletes old backups itself; the
  versions are a safety net for a delete by mistake.
- Block all public access.
- An access key that can only read, write, list and delete in that bucket, nothing else. On AWS:

```json
{
  "Version": "2012-10-17",
  "Statement": [
    { "Effect": "Allow", "Action": ["s3:ListBucket", "s3:GetBucketLocation"],
      "Resource": "arn:aws:s3:::quick-commerce-backups" },
    { "Effect": "Allow", "Action": ["s3:GetObject", "s3:PutObject", "s3:DeleteObject"],
      "Resource": "arn:aws:s3:::quick-commerce-backups/*" }
  ]
}
```

## First deploy

On the server, as a user in the `docker` group (the secrets and timers need `sudo`):

```shell
sudo git clone https://github.com/binay-dungdung/scaler-capstone-backend_quick-commerce.git /opt/quick-commerce
sudo chown -R "$USER" /opt/quick-commerce
cd /opt/quick-commerce
git checkout v1.0.0                      # the release whose images you deploy

cp deploy/env.example deploy/.env
nano deploy/.env                         # domains, IMAGE_TAG, mail, payments, SMS, backup bucket
sudo deploy/scripts/create-secrets.sh    # random passwords and keys in /etc/quick-commerce/secrets
```

`create-secrets.sh` makes the passwords, the JWT signing key, the OTP and webhook secrets and the backup encryption
key, and creates empty files for the keys you get from providers. Fill in those the settings switch on, for example:

```shell
printf '%s' 'the-secret-access-key' | sudo tee /etc/quick-commerce/secrets/backup-secret-access-key > /dev/null
```

| File | From |
| --- | --- |
| `backup-access-key-id`, `backup-secret-access-key` | the bucket's access key |
| `mail-password` | the SMTP server |
| `razorpay-key-secret`, `razorpay-webhook-secret` | Razorpay dashboard (key and webhook secret) |
| `stripe-secret-key`, `stripe-webhook-secret` | Stripe dashboard |
| `twilio-auth-token` | Twilio console |

Then copy the whole secrets folder somewhere off the server (a password manager or a vault). The backups can't be
read without `backup-encryption-key`, and a restored database only lets the servers in with the `db-password` it was
backed up with.

The images are private packages until you make them public, so log in to the registry once with a GitHub token that
has `read:packages`:

```shell
echo "$GITHUB_TOKEN" | docker login ghcr.io -u binay-dungdung --password-stdin
```

Start everything, then install the backup timers:

```shell
deploy/scripts/deploy.sh
sudo deploy/scripts/install-timers.sh
deploy/scripts/backup.sh base           # the first base backup now, not tonight
```

`deploy.sh` pulls the images, starts the stack, waits until every container is healthy and checks that
`https://API_DOMAIN/.well-known/jwks.json` answers. The first start takes a few minutes: Postgres initialises its
data directory (with data checksums on), the main server runs every migration, and Caddy gets the certificates.

Make yourself the first platform admin. Sign up through the API as any customer would (`POST /api/v1/auth/register`
and the emailed link), then on the server:

```shell
deploy/scripts/grant-admin.sh binay.dungdung@binaydungdung.example
```

The first admin can't be made through the API, because only an admin can grant roles. The script also writes the
grant to the role history. Later admins are granted through `PUT /api/v1/admin/accounts/{id}/roles/PLATFORM_ADMIN`.

Last, point the payment gateways' webhooks at `https://API_DOMAIN/api/v1/payments/webhooks/razorpay` and
`.../stripe`, and log in to `https://GRAFANA_DOMAIN` as `admin` with the password in `grafana-admin-password`.

## Releases

A release is a version tag. Pushing `v1.4.0` makes CI test everything (including this production setup, in both
layouts) and push the images tagged `1.4.0`. On the server:

```shell
cd /opt/quick-commerce
git fetch --tags && git checkout v1.4.0
deploy/scripts/deploy.sh 1.4.0
```

`deploy.sh 1.4.0` writes the tag to `deploy/.env`, takes a base backup, then replaces the servers one at a time
without stopping the API:

1. a container of the new release starts next to the running one;
2. once it is healthy, Caddy sends it requests too (it looks the service name up every 5 seconds);
3. the old container stops: it finishes the requests it has, Kafka hands its partitions to the new one, and open live
   update streams end and reconnect to the new one with `Last-Event-ID`.

A request whose connection fails during the switch is tried on the other container, so callers see no errors; CI
checks this with a client calling the API all through a deploy. If the new container never becomes healthy, it is
removed, the old one keeps serving, and `IMAGE_TAG` goes back.

The main server goes first because it runs the database migrations, which therefore must work with the release that
is still running for that minute. Add before you use, remove only in a later release: a new column is added
nullable (or with a default) in one release and made required in the next; a column is dropped only once no running
release reads it.

To roll back, deploy the previous tag: `deploy/scripts/deploy.sh 1.3.2`. That works whenever the migrations followed
the rule above. If a migration itself broke data, restore the database to just before the deploy (the deploy's own
base backup is there) and then deploy the previous tag.

The Postgres image has its own tag (`POSTGRES_IMAGE_TAG`), because a new one restarts the database. Change it in a
quiet hour and run `deploy/scripts/deploy.sh`; Postgres is down for the seconds it takes to restart.

### One app or three servers

`deploy/.env` picks the layout as `docker/split.env` does locally. For three servers, uncomment the four lines under
"Layout" and run `deploy/scripts/deploy.sh`: the search and tracking servers start, the main server restarts without
those parts, and Caddy routes their paths to them (`deploy/caddy/routes/split.caddy`, the same paths as
`proxy/split.conf`). Comment them out again to go back.

## Backups

Only Postgres holds data that can't be rebuilt, so only Postgres is backed up:

| Data | Backed up? | After a restore |
| --- | --- | --- |
| Postgres | yes: every change, encrypted, off the server | the restored database |
| Kafka | no | started empty; the outbox sends the events of the last hour again |
| Elasticsearch | no | the index is rebuilt from Postgres within a minute |
| Redis | no | empty; sessions and rate limits fill it again |
| Prometheus, Grafana | no | metrics history starts again; dashboards come from the repository |

How Postgres is backed up (WAL-G, in `deploy/postgres`):

- **Continuously**: Postgres writes every change to its write-ahead log (WAL) and hands each finished 16 MB segment to
  WAL-G, which compresses it (zstd), encrypts it (libsodium, with `backup-encryption-key`) and uploads it.
  `archive_timeout=60` closes a segment at least once a minute, so at most about a minute of committed work is not
  in the bucket yet (the recovery point objective).
- **Nightly**: at 02:30 India time, `deploy/scripts/backup.sh base` takes a base backup (a copy of the data
  directory, also compressed and encrypted) and deletes base backups older than `BACKUP_KEEP_DAYS` (14), keeping at
  least `BACKUP_KEEP_MIN` (7), together with the WAL only they needed. A restore can reach any second of those 14 days.
- **Before each deploy**: `deploy.sh` takes a base backup too.
- **Checked weekly**: on Sundays at 04:30 India time, `deploy/scripts/restore-drill.sh` restores the newest base
  backup and all WAL after it into a throwaway Postgres next to the live one, and checks it: every schema's
  migrations match live and none failed, the main tables have their rows, and `pg_amcheck` reads every table and
  index for corruption. It then deletes the copy. Its time is the restore time to expect.

The timers come from `deploy/systemd` (`sudo deploy/scripts/install-timers.sh`). See them and their logs with:

```shell
systemctl list-timers 'quick-commerce-*'
journalctl -u quick-commerce-backup -u quick-commerce-restore-drill --since today
deploy/scripts/backup.sh list
```

Every five minutes `backup.sh status` writes the backup state for Prometheus (through node-exporter), and these
alerts email `ALERT_EMAIL_TO` (`deploy/monitoring/backup-alerts.yml`):

| Alert | Fires when |
| --- | --- |
| QuickCommerceBackupTooOld | no base backup has finished for 26 hours |
| QuickCommerceWalArchivingFailing | archiving fails or more than 10 segments wait, for 10 minutes; WAL then piles up on the disk |
| QuickCommerceBackupStatusMissing | the status has not been written for 15 minutes |
| QuickCommerceRestoreDrillFailed / TooOld | the last drill failed, or none has passed for 8 days |
| QuickCommerceDiskFilling | less than 15% of the disk is free |
| QuickCommerceServerMissing | no main server container is running |

The app's own alerts (errors, slow requests, stuck outbox, payment gateways and the rest, in `observability/prometheus/alerts.yml`) are in
the same Prometheus.

## Restore the database

`deploy/scripts/restore.sh` restores into a **new** volume and keeps the current one as it was, so a restore can be
undone by pointing `POSTGRES_VOLUME` in `deploy/.env` back at the old volume.

| What happened | Run |
| --- | --- |
| A bad change: a wrong update, a delete, a broken migration | `deploy/scripts/restore.sh 2026-12-13T04:30:00Z` (UTC, just before it) |
| The database volume is lost or corrupt | `deploy/scripts/restore.sh latest` |
| The server is lost | a new server as in "First deploy", with the **same** `deploy/.env` and secrets folder (not `create-secrets.sh`), then `deploy/scripts/restore.sh latest` and `sudo deploy/scripts/install-timers.sh` |

Find the moment from the audit log (`GET /api/v1/admin/audit-records`), the server logs or Postgres' own log. A time
after the last archived segment fails safely: Postgres stops and says the target was not reached; use `latest`.

What the script does, and asks you to confirm first by typing the API domain:

1. stops the servers, so nothing writes (Caddy answers 502 meanwhile);
2. fetches the newest base backup that finished before the target into a new volume;
3. starts Postgres, which replays the archived WAL up to the target and opens on a new timeline;
4. empties Kafka and the search index, and marks the outbox events published in the last hour before the target
   as not sent, so the relay sends them again. Events after the target describe changes the database no longer has,
   so they must not reach the consumers; the events just before it may not have been consumed yet. Consumers skip
   the ones they had already handled, because `processed_events` is restored with everything else;
5. starts everything and takes a base backup of the restored database.

In the tests below, a restore of a small database took about a minute from start to the API answering again.

After a restore, everything after the target is gone, including things that happened outside the database:

- **Payments**: a customer may have paid at the gateway for an order the database no longer has. Look in the
  Razorpay and Stripe dashboards for payments after the target and refund them there.
- **Sessions**: logins and logouts after the target are undone. A session ended after it is active again until its
  tokens expire; a refresh token rotated after it no longer works, so those users log in again. After a restore that
  undoes a security incident, end every session (change the JWT signing key, as in key rotation).
- **Emails**: an order email sent after the target may be sent again when its event is replayed.

When the restored data has been checked, delete the old volume (`docker volume ls`, then `docker volume rm`).

## Logs, metrics and alerts

- **Logs**: each container's console log, capped by Docker. `docker compose -f deploy/compose.yaml logs -f
  quick-commerce-server` follows one; the servers log ECS JSON. Shipping them to the Elasticsearch, Logstash and
  Kibana setup in `observability/` (Filebeat reading the containers' logs) is not set up yet, so the log panels of the overview
  dashboard stay empty.
- **Metrics**: Grafana at `https://GRAFANA_DOMAIN` with the dashboards in `observability/grafana/dashboards`. Prometheus and Alertmanager
  are not published; reach them through the server, for example
  `docker compose -f deploy/compose.yaml exec prometheus wget -qO- localhost:9090/api/v1/alerts`.
- **Alerts**: by email, through the app's SMTP server, to `ALERT_EMAIL_TO`.

## Secrets

Each container reads its secrets as files in `/run/secrets`, never as environment variables, so `docker inspect`
doesn't show them. To change one, write the new value to its file and restart what uses it:

| Secret | How to change it |
| --- | --- |
| `db-password` | `ALTER ROLE quick_commerce PASSWORD '...'` in Postgres first, then the file, then `deploy/scripts/deploy.sh` |
| `jwt-private.pem` | the key rotation in local-setup.md: add the new key next to the old one, retire the old one after the token lifetime |
| `redis-password`, `elasticsearch-password` | the file, then `docker compose ... up -d --force-recreate` for that service and the servers |
| `backup-encryption-key` | never in place: a new key can't read the old backups. Start a new backup prefix (`WALG_S3_PREFIX`) with the new key, take a base backup, and keep the old key until the old prefix is past its retention |
| provider keys | the file, then `deploy/scripts/deploy.sh 1.x.y` with the running tag, which replaces the servers one at a time |

## Test the setup on your machine

`deploy/test/run.sh` runs this whole setup on one machine, as CI's `deploy-test` job does for both layouts. It adds
an S3-compatible store (versitygw) and Mailpit (`deploy/test/compose.yaml`), uses `*.localhost` names with
certificates from Caddy's own authority, and never touches `deploy/.env`:

```shell
mvn -B package -DskipTests
deploy/test/run.sh             # one app; deploy/test/run.sh split for three servers
```

It deploys the stack, checks HTTPS, HSTS, CORS and that the management ports are not reachable, takes a base backup,
runs the Postman walkthroughs through Caddy, deploys a new tag while a client keeps calling the API (no request may
fail), runs the restore drill, then makes a bad change and restores the database to the second before it, and checks
that the data, the search index and the backups are back. Caddy listens on ports 18080 and 18443 instead of 80 and
443 (`EDGE_HTTP_PORT` and `EDGE_HTTPS_PORT` in `deploy/test/test.env`), so a machine that already uses those can run
it. It needs ports 18080, 18443 and 8025 free, and adds the three `*.localhost` names to `/etc/hosts` (with sudo)
when they are missing.
