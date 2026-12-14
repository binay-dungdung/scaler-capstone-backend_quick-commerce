# Postman collection

`quick-commerce.postman_collection.json` holds every endpoint of the Quick Commerce API and a set of end-to-end
walkthroughs that check every answer. It works in the Postman app and with newman, Postman's command line runner.

| Folder | What it has |
| --- | --- |
| Walkthroughs | 12 stories in order, from an empty database to a delivered order, a refunded payment and a deleted account. Every step checks its answer. The steps are listed in `docs/walkthroughs.md` |
| Reference | Every endpoint once, grouped by module, with an example body and what it answers |

| Environment | `baseUrl` |
| --- | --- |
| `environments/local.postman_environment.json` | `http://localhost:8080`, the app run as one server |
| `environments/proxy.postman_environment.json` | `http://localhost:8000`, nginx in front of one app or the three servers (`proxy/compose.yaml`) |

Both environments point `mailpitUrl` at Mailpit on `http://localhost:8025`, which catches the app's emails, and hold
the walkthrough accounts (`binay.admin@example.com`, `binay.operator@example.com`, `binay.rider@example.com`,
`binay@example.com`), their password, and the store and home locations. `webhookSecret` is empty: set it to the
server's `PAYMENT_WEBHOOK_SECRET` (as the current value, which Postman keeps on this machine) so the walkthroughs can
sign the simulated gateway's webhooks.

## Start the server for the walkthroughs

The walkthroughs add a store, products and accounts with fixed names, so they need an empty database. `compose.yaml`
starts Postgres, Redis, Kafka and Mailpit with their own volume, so the everyday local database is never touched.
Stop the everyday containers first if they hold the same ports. From the repo root:

```shell
docker compose -f postman/compose.yaml up -d --wait
mvn -B -q install -DskipTests
```

Then start the app with the same JWT key and webhook secret as in `docs/local-setup.md`, emails going to Mailpit and
the simulated payment gateway on:

```shell
export IDENTITY_JWT_PRIVATE_KEY="$(cat ~/Documents/workspaces/scaler/.scaler-capstone/secrets/jwt-private.pem)"
export PAYMENT_WEBHOOK_SECRET="$(cat ~/Documents/workspaces/scaler/.scaler-capstone/secrets/payment-webhook-secret)"
export IDENTITY_OTP_SECRET="$(openssl rand -hex 32)"
export DB_PASSWORD=walkthrough PAYMENT_SIMULATED_ENABLED=true
export EMAIL_SENDER=smtp EMAIL_FROM='Quick Commerce <no-reply@binaydungdung.example>'
export MAIL_HOST=localhost MAIL_PORT=1025 MAIL_STARTTLS=false
java -jar quick-commerce-server/target/quick-commerce-server.jar
```

Two background jobs decide how long the walkthroughs wait: the rider assignment job (every 15 seconds) and the refund
sender (every 30 seconds). With the defaults a run takes about a minute. To make it take about 20 seconds, also
export these before starting the app:

```shell
export DELIVERY_RIDERASSIGNMENT_INTERVAL=PT2S PAYMENT_REFUNDS_INTERVAL=PT2S
```

## Run the walkthroughs with newman

`run.sh` needs Node.js 18 or later (it runs newman through `npx` when newman is not installed) and the same
`PAYMENT_WEBHOOK_SECRET` as the server:

```shell
postman/run.sh
```

It runs folder 1, which signs the platform admin up, gives that account the PLATFORM_ADMIN role with one SQL
statement in the walkthrough database (nobody can grant the first admin role through the API), and then runs folders 2
to 11. newman prints each request and check, and the script ends with exit code 0 only when every check passed. The
reports are kept in `postman/results/` (left out of git). Extra arguments go to newman, for example
`postman/run.sh --env-var baseUrl=http://localhost:8000` to go through the proxy.

To run them again, start from an empty database. Stop the app, then:

```shell
docker compose -f postman/compose.yaml down -v
docker compose -f postman/compose.yaml up -d --wait
```

and start the app again. The first walkthrough step fails with "the database is empty" when this was skipped.

To run them against the whole backend in Docker (`compose.yaml` at the repo root, see "Run everything in Docker" in
`docs/local-setup.md`) instead, point the script's SQL step at that compose file and go through nginx; CI does this
for both layouts on every push:

```shell
export PAYMENT_WEBHOOK_SECRET="$(cat ~/.scaler-capstone/docker-secrets/payment-webhook-secret)"
COMPOSE_FILE=../compose.yaml postman/run.sh --env-var baseUrl=http://localhost:8000
```

## Use it in the Postman app

1. Import `quick-commerce.postman_collection.json` and both files in `environments/` (File > Import, pick all three).
2. Pick the `Quick Commerce local` environment and set `webhookSecret`.
3. Run folder 1 of Walkthroughs with the Collection Runner, run the SQL statement in that folder's description, then
   run folders 2 to 11 the same way. Or open a folder and send its requests one by one, top to bottom.

Every request saves what the next ones need (tokens per role, store, products, orders) in collection variables, so a
Reference request works after the walkthroughs ran, or after filling its variables in by hand. Each walkthrough
request's Tests tab shows what it checks.

Steps that wait for background work (an email, the rider assignment job, the refund sender, a Kafka consumer) ask
again every second or so, up to about a minute. That needs a collection run; when sending by hand, press Send again
until the checks pass.

Folder 12, logging in with an SMS code, is by hand only. Locally no SMS is sent: start the server with
`LOGGING_LEVEL_COM_BINAYDUNGDUNG_QUICKCOMMERCE_NOTIFICATION_SMS=DEBUG`, send the code, copy the six digits from the
log into the `smsCode` collection variable and send the next request.

## Keeping it in step with the API

`PostmanCollectionTest` in `quick-commerce-server` reads this folder during `mvn verify` and fails the build when:

- an endpoint of the app has no request in the Reference folder,
- a request calls a method and path the app does not have,
- a walkthrough request has no `pm.test`,
- the collection uses a `{{variable}}` that neither the collection nor an environment defines,
- `run.sh` does not run exactly the walkthrough folders that are not "by hand".

After adding an endpoint, add a request to the Reference folder in the Postman app, export the collection
(Collection v2.1) over `quick-commerce.postman_collection.json`, and run `mvn verify`.
