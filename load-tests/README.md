# Load tests

k6 scripts that put a realistic mix of traffic on one running Quick Commerce server and say whether it stayed within
its targets. Every scenario goes through the public API with real logins, so a run exercises the same code, database
queries, Kafka events and Elasticsearch searches as production traffic.

| Scenario | Who | What one iteration does |
| --- | --- | --- |
| `browse` | Visitor, not logged in | Serving store, delivery estimate, categories, a category's products with their stock, a search or suggestions, one product |
| `shop` | Customer | Search, 1 to 4 popular products into the cart, checkout, place the order (cash on delivery, or online through the simulated gateway's signed webhook), then the tracking screen |
| `login` | Customer on a new phone | Log in, read the account, refresh the tokens, log out |
| `fulfil` | Store operator, one per store | For the whole run: take new orders, pick them, pack them |
| `ride` | Rider, one per rider | For the whole run: start a shift, send the location while waiting, pick up, ride (location on the way), deliver |

`browse`, `shop` and `login` arrive at a fixed rate whatever the server does (an open model), the way real users do,
so a slow server shows up as growing latency and more virtual users, not as fewer requests. `fulfil` and `ride` are
the staff that keep orders moving, so stores don't fill up with open orders and start refusing checkouts.

## What you need

- Docker, Java 17 and Maven, as for the app.
- k6 2.4 or later: `brew install k6`, or a binary from <https://github.com/grafana/k6/releases>.
- A machine you can spare for the run. k6 and the app on the same laptop compete for CPU; for numbers you compare
  over time, run k6 on a second machine (see "Running k6 from another machine").

## Run it

All commands from the repo root.

1. Start Postgres, Redis, Kafka and Elasticsearch for the load test. They use their own Docker volumes, so the
   everyday local database is never touched. Stop the everyday containers first if they hold the same ports.

   ```shell
   docker compose -f load-tests/compose.yaml up -d --wait
   ```

2. Build and start the app the way it runs in production, from the jar, with search on Elasticsearch. Use the same
   JWT key and webhook secret as in `docs/local-setup.md`:

   ```shell
   mvn -B -q install -DskipTests
   export DB_PASSWORD=load-test SEARCH_INDEX_ENABLED=true SEARCH_INDEX_REPLICAS=0 PAYMENT_SIMULATED_ENABLED=true
   export IDENTITY_JWT_PRIVATE_KEY="$(cat ~/Documents/workspaces/scaler/.scaler-capstone/secrets/jwt-private.pem)"
   export PAYMENT_WEBHOOK_SECRET="$(cat ~/Documents/workspaces/scaler/.scaler-capstone/secrets/payment-webhook-secret)"
   export IDENTITY_OTP_SECRET="$(openssl rand -hex 32)"
   export LOG_FILE=logs/quick-commerce.log
   java -jar quick-commerce-server/target/quick-commerce-server.jar
   ```

   `LOG_FILE` keeps the run's logs (ECS JSON) for afterwards, for Filebeat or for `grep`.

3. Add the accounts (once per database). They all have the password `load-test-password`. The script refuses to run on
   a database with any other account:

   ```shell
   docker compose -f load-tests/compose.yaml exec -T postgres \
     psql -U quick_commerce -d quick_commerce < load-tests/seed/accounts.sql
   ```

   `-v customers=20000 -v riders=120 -v stores=4` change the counts (defaults 10000, 60 and 3). Pass the same numbers
   to k6 as `-e CUSTOMERS=20000 -e RIDERS=120 -e STORES=4`. Every virtual user that shops needs a customer of its own,
   and k6 numbers virtual users across all scenarios, so a stress run at `SCALE=2` needs about 5,000.

4. Add stores, the catalog (164 products), stock and the riders' stores through the API (once; running it again only
   adds what is missing):

   ```shell
   k6 run load-tests/seed.js
   ```

5. Check the setup with the smoke profile (about 2 minutes), then run a real profile:

   ```shell
   load-tests/run.sh smoke -e PAYMENT_WEBHOOK_SECRET="$PAYMENT_WEBHOOK_SECRET"
   load-tests/run.sh load -e PAYMENT_WEBHOOK_SECRET="$PAYMENT_WEBHOOK_SECRET"
   ```

   Without `PAYMENT_WEBHOOK_SECRET` every order is cash on delivery.

`run.sh` prints k6's summary and keeps it in `load-tests/results/<profile>-<time>.txt`, with the numbers as JSON next to
it. k6 exits with code 99 when a threshold failed.

To start again from nothing: `docker compose -f load-tests/compose.yaml down -v`, then steps 1 to 4.

## Profiles

Rates are at `SCALE=1`; `-e SCALE=2` doubles every arrival rate.

| Profile | Shape | Length | Use it to |
| --- | --- | --- | --- |
| `smoke` | A few iterations of each scenario | ~2 min | Check scripts and setup after a change |
| `load` | Ramp to 15 browsing sessions, 1.5 orders and 0.5 logins a second, hold 6 minutes | 10 min | Check the targets hold at the expected peak |
| `stress` | Steps of 1x, 2x, 3x, 4x and 5x the load rates, 3 minutes each | 17 min | Find where latency or errors start to climb |
| `spike` | 1x, then 5x within 10 seconds for a minute, then back | 8 min | Check the server takes a sudden rush and recovers |
| `soak` | 1x for `SOAK_MINUTES` (default 60) | 64 min+ | Find leaks: heap, connections, outbox or table growth |

At `SCALE=1` the `load` profile sends about 140 requests a second. Riders limit how many orders a store can take
(10 open orders plus 2 per rider on shift), so past a point checkouts get `409 STORE_BUSY`. That is the app working as
designed; the run counts those under `checkouts_refused{reason:STORE_BUSY}`. To measure the server alone without that
limit, start the app with `DELIVERY_CAPACITY_BASEORDERS=100000`.

## Targets

The thresholds in `test.js` are the targets a run must meet. Smoke checks only failures, checks and stock, because a
few requests to a server that has just started say nothing about latency.

| What | Target |
| --- | --- |
| Failed requests (status other than expected) | under 1% |
| Checks | over 99% pass |
| Reads, p95 / p99 | 300 ms / 1 s |
| Writes, p95 / p99 | 500 ms / 1.5 s |
| Search, p95 | 300 ms |
| Checkout and place order, p95 | 800 ms |
| Rider location, p95 | 200 ms |
| Login (login scenario), p95 | 1.5 s (BCrypt strength 12 is meant to be slow) |
| Packed order waiting for a rider, p95 | 30 s |
| Checkouts refused for stock | none (the seed stocks 100,000 units of everything) |

## Settings

| Variable | Default | Meaning |
| --- | --- | --- |
| `BASE_URL` | `http://localhost:8080` | The server under test |
| `PROFILE` | `smoke` | Set by `run.sh` from its first argument |
| `SCALE` | `1` | Multiplies every arrival rate |
| `BROWSE_RATE`, `SHOP_RATE`, `LOGIN_RATE` | `15`, `1.5`, `0.5` | Arrivals per second at `SCALE=1` |
| `SCENARIOS` | all | Comma list, such as `browse` or `shop,fulfil,ride` |
| `CUSTOMERS`, `RIDERS`, `STORES` | `10000`, `60`, `3` | Must match what `accounts.sql` added |
| `LOGIN_ACCOUNTS` | `1000` | The last customers, kept for the login scenario |
| `PAYMENT_WEBHOOK_SECRET` | none | The app's `PAYMENT_WEBHOOK_SECRET`; turns on online payments |
| `ONLINE_SHARE` | `0.3` | Share of orders paid online, when the secret is set |
| `PICK_SECONDS` | `2` | Time an operator takes to pick a batch of orders |
| `TRIP_STEPS`, `TRIP_STEP_SECONDS` | `4`, `2` | A rider's trip: location updates and the time between them |
| `SOAK_MINUTES` | `60` | Length of the soak profile's steady part |
| `STOCK` | `100000` | Units `seed.js` keeps of each product in each store |
| `DEBUG` | off | Logs the body of every failed check |

The login scenario uses the last `LOGIN_ACCOUNTS` customers and shoppers the rest: an account keeps at most 10
sessions, so login traffic on a shopper's account would end the shopper's session.

## Watch a run in Grafana

With the observability stack running (`docker compose -f observability/compose.yaml up -d`), let k6 push its numbers
to Prometheus:

```shell
export K6_PROMETHEUS_RW_SERVER_URL=http://localhost:9090/api/v1/write
load-tests/run.sh load
```

The "Quick Commerce: Load test" dashboard (<http://localhost:3001>) shows k6's requests, latency, failures, orders and
virtual users next to the server's own latency, CPU, database pool, Tomcat threads, outbox and Kafka lag, so a slow
endpoint can be traced to its cause. Pick the run under "Test run".

## One app or three servers

To compare the two layouts (docs/local-setup.md, "Run as one app or as three servers"), put nginx from `proxy/` in
front and run k6 against it, so both layouts get the same extra hop:

```shell
PROXY_LAYOUT=one-app docker compose -f proxy/compose.yaml up -d --wait   # or leave PROXY_LAYOUT out for three servers
load-tests/run.sh load -e BASE_URL=http://localhost:8000 -e PAYMENT_WEBHOOK_SECRET="$PAYMENT_WEBHOOK_SECRET"
```

Start every server with Docker's private range in `TRUSTED_PROXIES`, as shown there. Empty the database and seed it
again between layouts, so both start from the same data. Per-step numbers of a stress run need each request's
timing: add `--out csv=load-tests/results/stress.csv.gz` to the `run.sh` command.

## How the client IP works

Logins and sign-ups are limited per client IP. The app reads the client IP from `X-Forwarded-For` only when the
request comes from a trusted proxy (`TRUSTED_PROXIES`, 127.0.0.1 by default), as it would behind the production load
balancer. The scripts send a different `X-Forwarded-For` for each virtual user, so the limits see thousands of phones,
as in production, instead of one machine. This only works when k6 reaches the app from a trusted address.

## Running k6 from another machine

Point `BASE_URL` at the app and add that machine's address to the app's `TRUSTED_PROXIES` (a regular expression, such
as `127\.0\.0\.1|192\.168\.1\.20`); without it every login comes from one IP and hits the 30-a-minute login limit.
Never run these scripts against production: they need the load-test accounts and leave thousands of orders behind.
