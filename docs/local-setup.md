# Local setup

There are two ways to run the backend on a laptop:

- Everything in Docker, with nothing else installed but Docker: see "Run everything in Docker" below. This is the
  quickest way to try the API.
- The server from Maven or IntelliJ, with Postgres, Redis and Kafka in Docker. This is the way to work on the code,
  and most sections below assume it.

You need Java 17, Maven 3.9, Docker, and `jq` for the curl examples. The Postman walkthroughs also need Node.js 18 or
later. The commands are for macOS with zsh; on Linux, use `~/.bashrc` and `xclip` in place of `~/.zshrc` and `pbcopy`.

## Secrets

The server needs three secrets that never go in the repo: an RSA private key that signs access tokens, a secret that
signs the simulated payment gateway's webhooks, and a secret that hashes SMS login codes. Make them once per machine:

```shell
mkdir -p ~/.scaler-capstone/secrets && cd ~/.scaler-capstone/secrets
openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -out jwt-private.pem
openssl rand -hex 32 > payment-webhook-secret
openssl rand -hex 32 > otp-secret
chmod 600 jwt-private.pem payment-webhook-secret otp-secret
```

The key's id defaults to `2026-11-key-1`. Set `IDENTITY_JWT_KEY_ID` only after a key rotation (see "Rotate the
signing key" below).

Tests don't need these. They make their own.

## Postgres, Redis and Kafka

The server needs Postgres 16, Redis 7 and Kafka. Start them in Docker (pick your own database password):

```shell
docker run -d --name quick-commerce-db \
  -e POSTGRES_DB=quick_commerce \
  -e POSTGRES_USER=quick_commerce \
  -e POSTGRES_PASSWORD=change-me \
  -p 127.0.0.1:5432:5432 \
  -v quick-commerce-db:/var/lib/postgresql/data \
  postgres:16-alpine

docker run -d --name quick-commerce-redis \
  -p 127.0.0.1:6379:6379 \
  redis:7-alpine

docker run -d --name quick-commerce-kafka \
  -e KAFKA_NODE_ID=1 \
  -e KAFKA_PROCESS_ROLES=broker,controller \
  -e KAFKA_LISTENERS=PLAINTEXT://:9092,CONTROLLER://:9093 \
  -e KAFKA_ADVERTISED_LISTENERS=PLAINTEXT://localhost:9092 \
  -e KAFKA_CONTROLLER_LISTENER_NAMES=CONTROLLER \
  -e KAFKA_LISTENER_SECURITY_PROTOCOL_MAP=CONTROLLER:PLAINTEXT,PLAINTEXT:PLAINTEXT \
  -e KAFKA_CONTROLLER_QUORUM_VOTERS=1@localhost:9093 \
  -e KAFKA_OFFSETS_TOPIC_REPLICATION_FACTOR=1 \
  -e KAFKA_TRANSACTION_STATE_LOG_REPLICATION_FACTOR=1 \
  -e KAFKA_TRANSACTION_STATE_LOG_MIN_ISR=1 \
  -p 127.0.0.1:9092:9092 \
  apache/kafka-native:3.9.1
```

The ports are bound to `127.0.0.1` because Redis and Kafka run here without passwords. Redis needs no volume: it
only holds a copy of each session's status and the rate limit counters, and the server rebuilds them. Kafka keeps its
log inside the container, so `docker rm` drops the events that were not consumed yet.

`DB_URL` and `DB_USERNAME` default to `jdbc:postgresql://localhost:5432/quick_commerce` and `quick_commerce`,
`REDIS_HOST` and `REDIS_PORT` to `localhost` and `6379`, and `KAFKA_BOOTSTRAP_SERVERS` to `localhost:9092`, so only the
database password has to be set. In other environments set `REDIS_PASSWORD` and `REDIS_SSL=true` as well.

Flyway creates one schema per module (`identity`, `storenetwork`, `catalog`, `inventory`, `cart`, `ordering`,
`payment`, `delivery`, `notification`, `messaging`, `audit`) and their tables on the first start. Each schema is
migrated from its module's `db/migration/<schema>` folder and keeps its own history table. Hibernate only checks that
the tables match the entities and never changes them.

Product search uses Postgres full-text search unless `SEARCH_INDEX_ENABLED=true`, so Elasticsearch is not needed
here. "Run as one app or as three servers" below starts one.

Stop them with `docker stop quick-commerce-db quick-commerce-redis quick-commerce-kafka` and start them again with
`docker start` and the same names.

If Redis is stopped, the server keeps working and checks sessions in Postgres. It logs one warning every 5 seconds
while Redis is unreachable, and `/actuator/health` returns `DOWN` because it includes Redis. The liveness and
readiness probes stay `UP`.

## Run the server

The server is the `quick-commerce-server` module (main class
`com.binaydungdung.quickcommerce.QuickCommerceApplication`). In one terminal, set the variables:

```shell
SECRETS=~/.scaler-capstone/secrets
export IDENTITY_JWT_PRIVATE_KEY="$(cat $SECRETS/jwt-private.pem)"
export PAYMENT_WEBHOOK_SECRET="$(cat $SECRETS/payment-webhook-secret)"
export IDENTITY_OTP_SECRET="$(cat $SECRETS/otp-secret)"
export DB_PASSWORD=change-me
export PAYMENT_SIMULATED_ENABLED=true
export API_DOCS_ENABLED=true
```

Add them to `~/.zshrc` to keep them. `PAYMENT_SIMULATED_ENABLED=true` turns on the simulated payment gateway, which
takes online payments when no real gateway is set up. Then, from the repo root:

```shell
mvn -q install -DskipTests
mvn -pl quick-commerce-server spring-boot:run
```

The first command puts every module in the local Maven repository, because running one module on its own picks up the
others from there. Run it again after changing any module other than `quick-commerce-server`.

To run it from IntelliJ instead:

1. `File > Open`, pick the repo folder, and let IntelliJ load it as a Maven project.
2. `File > Project Structure > Project`: set the SDK to Java 17.
3. `Settings > Build, Execution, Deployment > Compiler > Annotation Processors`: tick Enable annotation processing
   (Lombok needs it).
4. Copy the private key as one line, because the environment variable field takes no line breaks. The server ignores
   spaces and line breaks inside the key:
   `tr -d '\n' < ~/.scaler-capstone/secrets/jwt-private.pem | pbcopy`
5. Open `QuickCommerceApplication.java` in `quick-commerce-server`, click the run icon next to the class and choose
   Modify Run Configuration. Check that the module is `quick-commerce-server` and the JDK is 17.
6. In Environment variables, add one row for each variable above, with the key from step 4 and the contents of the
   two secret files. IntelliJ keeps them in `.idea/workspace.xml`, which `.gitignore` leaves out of git.

IntelliJ builds the other modules itself, so `mvn install` is not needed there. Apps started from the Dock don't read
`~/.zshrc`, which is why the variables go in the run configuration.

The log ends with `Started QuickCommerceApplication`. The server listens on port 8080:

```shell
curl http://localhost:8080/actuator/health
curl -i http://localhost:8080/.well-known/jwks.json
```

The first returns `{"status":"UP"}`, the second the public key set. With `API_DOCS_ENABLED=true`, open
http://localhost:8080/swagger-ui.html. Call login or register there, copy the `accessToken`, click Authorize and paste
it (without "Bearer ") to try the other endpoints. The raw document is at http://localhost:8080/v3/api-docs. Without
the variable, both paths return 404.

Stop the server with Ctrl+C.

The server deletes expired sessions and refresh tokens every hour (first run one hour after startup), keeping them
for 7 days after they stopped working. To watch it locally, start the server with a shorter interval and no history:

```shell
export IDENTITY_SESSIONS_CLEANUP_INTERVAL=PT10S
export IDENTITY_SESSIONS_CLEANUP_KEEPFOR=PT0S
```

The log shows `session cleanup deleted sessions=1 refreshTokens=0` after a logout. Unset both variables afterwards.
The session cap is `IDENTITY_SESSIONS_MAXACTIVEPERACCOUNT` (default 10). Spring maps these variables to settings
whose names have dashes, so write them without the dashes.

## Payment gateways in test mode (optional)

The simulated gateway takes new payments by default. To send them to Razorpay's or Stripe's test mode instead, keep
the test keys next to the other secrets and export, for Razorpay:

```shell
export RAZORPAY_ENABLED=true
export PAYMENT_GATEWAY=RAZORPAY
export RAZORPAY_KEY_ID="$(cat $SECRETS/razorpay-key-id)"
export RAZORPAY_KEY_SECRET="$(cat $SECRETS/razorpay-key-secret)"
export RAZORPAY_WEBHOOK_SECRET="$(cat $SECRETS/razorpay-webhook-secret)"
```

or for Stripe:

```shell
export STRIPE_ENABLED=true
export PAYMENT_GATEWAY=STRIPE
export STRIPE_SECRET_KEY="$(cat $SECRETS/stripe-secret-key)"
export STRIPE_PUBLISHABLE_KEY="$(cat $SECRETS/stripe-publishable-key)"
export STRIPE_WEBHOOK_SECRET="$(cat $SECRETS/stripe-webhook-secret)"
```

A gateway's webhooks reach a laptop only through a tunnel; without one, the expiry job still asks the gateway about
each payment whose time ran out. Keep `PAYMENT_SIMULATED_ENABLED=true` while payments started on the simulated gateway
are still pending, so that job can check them. With the keys exported,
`mvn -pl payment test -Dtest=RazorpaySandboxTest` and `mvn -pl payment test -Dtest=StripeSandboxTest` call the
gateways' real test APIs.

## Gateway failover (optional)

When the gateway for new payments does not answer in time, answers with an error, or has failed 5 times in a row in
the last 30 seconds, a new payment goes to the next gateway in `PAYMENT_FALLBACK_GATEWAYS` (a comma-separated list,
empty by default). A payment that already has a gateway order never moves. To try it with Razorpay in test mode, add:

```shell
export PAYMENT_FALLBACK_GATEWAYS=SIMULATED
```

then stop Razorpay from answering, for example by turning off Wi-Fi, and place an online order: the log shows
`Payment ... went to the fallback gateway SIMULATED`, and after 5 failures `RAZORPAY failed 5 times in a row; its
circuit is open for PT30S`. SIMULATED is refused as a fallback while any gateway uses live keys. In production the
list names real gateways only, for example `PAYMENT_GATEWAY=RAZORPAY` and `PAYMENT_FALLBACK_GATEWAYS=STRIPE`.

The gauge `payment.gateway.circuit_open` (tag `gateway`) is 1 while a gateway's calls are refused, and the counter
`payment.payments.started_on_fallback` (tag `gateway`) counts payments a fallback took. The circuit settings are
`PAYMENT_CIRCUITBREAKER_FAILURESTOOPEN` and `PAYMENT_CIRCUITBREAKER_OPENFOR`, again without dashes.

## Get an access token

Every endpoint except health, info, the public key set, the sign-in endpoints and the public catalog, search, store
and availability reads needs an access token. Get one by registering once and then logging in.

By default the server only logs emails. Start it with email logging at DEBUG, so the log shows each email with its
link. Emails go through an outbox table and are sent within 2 seconds:

```shell
LOGGING_LEVEL_COM_BINAYDUNGDUNG_QUICKCOMMERCE_NOTIFICATION_EMAIL=DEBUG mvn -pl quick-commerce-server spring-boot:run
```

Register. It answers 202 with no body every time; if the email already has an account, the log shows a "You already
have a Quick Commerce account" email instead of a link:

```shell
curl -i -X POST http://localhost:8080/api/v1/auth/register \
  -H 'Content-Type: application/json' \
  -d '{"email":"binay@example.com","password":"long-enough","displayName":"Binay"}'
```

Copy the part after `#token=` from the link in the log and confirm (answers 201 with a token pair):

```shell
curl -s -X POST http://localhost:8080/api/v1/auth/register/confirm \
  -H 'Content-Type: application/json' \
  -d '{"token":"PASTE_TOKEN"}'
```

The link starts with http://localhost:3000/register/confirm, the page a web app would have. Set
`REGISTRATION_LINK_URL` to change it.

Log in and keep both tokens:

```shell
LOGIN=$(curl -s -X POST http://localhost:8080/api/v1/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"email":"binay@example.com","password":"long-enough"}')
TOKEN=$(echo "$LOGIN" | jq -r .accessToken)
REFRESH=$(echo "$LOGIN" | jq -r .refreshToken)
```

Send the access token as a bearer token. A valid one gets 200, a missing or ended one gets 401:

```shell
curl -i -H "Authorization: Bearer $TOKEN" http://localhost:8080/actuator/metrics
```

The access token lasts 15 minutes. Get a new pair with the refresh token. Each refresh token works once, so keep the
new one:

```shell
LOGIN=$(curl -s -X POST http://localhost:8080/api/v1/auth/refresh \
  -H 'Content-Type: application/json' \
  -d "{\"refreshToken\":\"$REFRESH\"}")
TOKEN=$(echo "$LOGIN" | jq -r .accessToken)
REFRESH=$(echo "$LOGIN" | jq -r .refreshToken)
```

Log out this device (204), or every device of the account with `logout-all`:

```shell
curl -i -X POST -H "Authorization: Bearer $TOKEN" http://localhost:8080/api/v1/auth/logout
```

After a request with the token, Redis holds the session's status. It is `active` before logout and `ended` after:

```shell
docker exec quick-commerce-redis redis-cli --scan --pattern 'identity:session-status:*'
docker exec quick-commerce-redis redis-cli get identity:session-status:<session id from the line above>
```

## Reset a forgotten password

Start the server with email logging at DEBUG, as in "Get an access token". Ask for a link (answers 202 with no body
every time; an email without an account gets a note saying so, and a locked account a note that it is locked):

```shell
curl -i -X POST http://localhost:8080/api/v1/auth/password-reset \
    -H 'Content-Type: application/json' \
    -d '{"email":"binay@example.com"}'
```

The log shows a "Reset your Quick Commerce password" email. Copy the part after #token= from the link and set a new
password (answers 204):

```shell
curl -i -X POST http://localhost:8080/api/v1/auth/password-reset/confirm \
    -H 'Content-Type: application/json' \
    -d '{"token":"PASTE_TOKEN","password":"new-long-enough"}'
```

The log then shows a "Your Quick Commerce password was changed" email. Every session of the account has ended, so an
access token from before gets 401, and the refresh token gets 401 INVALID_REFRESH_TOKEN:

```shell
curl -i -H "Authorization: Bearer $TOKEN" http://localhost:8080/actuator/health/liveness
curl -i -X POST http://localhost:8080/api/v1/auth/refresh \
    -H 'Content-Type: application/json' \
    -d "{\"refreshToken\":\"$REFRESH\"}"
```

The old password now gets 401 INVALID_CREDENTIALS and the new one logs in. Using the same link again gets 400
INVALID_PASSWORD_RESET_LINK. A link lasts 30 minutes, and asking again makes the earlier link stop working.

The link starts with http://localhost:3000/password-reset, the page a web app will have. Set PASSWORD_RESET_LINK_URL
to change it. Every hour, links that expired more than 7 days ago are deleted, used or not.

## Email outbox

Register stores its email in `notification.email_outbox` in the same transaction, and a job sends it every 2
seconds. A sent email is deleted. A failed one is tried again after 30 seconds, then twice as long each time up to 30 minutes,
and after 8 attempts it is kept with `failed_at` set and its body erased, and deleted 7 days later. To watch an
email wait, slow the job down:

```shell
NOTIFICATION_EMAIL_OUTBOX_INTERVAL=PT1M LOGGING_LEVEL_COM_BINAYDUNGDUNG_QUICKCOMMERCE_NOTIFICATION_EMAIL=DEBUG \
      mvn -pl quick-commerce-server spring-boot:run
```

Register, then look at the table before the minute is up:

```shell
docker exec quick-commerce-db psql -U quick_commerce -d quick_commerce \
      -c 'SELECT recipient, subject, attempts, next_attempt_at, failed_at FROM notification.email_outbox'
```

After the job runs, the log shows `email outbox sent id=... attempt=1` and the table is empty.

## Send real email with Mailpit

By default the app only logs emails. To see them as real emails, run Mailpit, a local mail server with a web inbox.
It sends nothing to the internet.

```shell
docker run -d --name quick-commerce-mailpit \
      -p 127.0.0.1:1025:1025 \
      -p 127.0.0.1:8025:8025 \
      axllent/mailpit:v1.27.11
```

Start the server with these variables in the same terminal:

```shell
export EMAIL_SENDER=smtp
export EMAIL_FROM='Quick Commerce <no-reply@binaydungdung.example>'
export MAIL_HOST=localhost
export MAIL_PORT=1025
export MAIL_STARTTLS=false
mvn -pl quick-commerce-server spring-boot:run
```

`MAIL_STARTTLS=false` is only for Mailpit, which has no TLS here. Everywhere else leave it out: the default `true`
refuses to send without STARTTLS.

Register as in "Get an access token" and open http://localhost:8025. The email with the registration link is there,
and the log shows `email outbox sent id=... attempt=1`.

With `EMAIL_SENDER=smtp` the server refuses to start without `MAIL_HOST` or with a missing or invalid `EMAIL_FROM`.

Other environments set these variables:

| Variable | Default | Meaning |
| --- | --- | --- |
| `EMAIL_SENDER` | `log` | `log` or `smtp` |
| `EMAIL_FROM` | none | From address, required for `smtp` |
| `MAIL_HOST` | none | SMTP server, required for `smtp` |
| `MAIL_PORT` | `587` | SMTP submission port |
| `MAIL_USERNAME`, `MAIL_PASSWORD` | none | Login, when the server needs one |
| `MAIL_STARTTLS` | `true` | Require STARTTLS before login and sending |
| `MAIL_CONNECT_TIMEOUT_MS`, `MAIL_READ_TIMEOUT_MS`, `MAIL_WRITE_TIMEOUT_MS` | `5000`, `10000`, `10000` | Timeouts |

An email the server refuses for good, for example an unknown recipient (5xx), is given up on at once. When the server
cannot be reached, drops the connection or refuses the sender address, the outbox stops, puts the emails it has not
tried back without using up their attempts, and tries again after 30 seconds (`pause-after-failure`). Try it: stop
Mailpit with `docker stop quick-commerce-mailpit`, register, and the log shows
`email outbox paused until ... because the email provider could not be reached putBack=1`. Start it again with
`docker start quick-commerce-mailpit`, and the email arrives within 30 seconds, still on attempt 1.

### Outbox metrics

`/actuator/metrics` is for platform admins only; health and info stay open. To get an admin token locally, register
and confirm as usual, add the role and log in again, because the role goes into the token at login:

```shell
docker exec quick-commerce-db psql -U quick_commerce -d quick_commerce -c \
  "INSERT INTO identity.account_roles (account_id, role)
   SELECT id, 'PLATFORM_ADMIN' FROM identity.accounts WHERE email = 'binay@example.com';"
```

| Metric | What it shows |
| --- | --- |
| `notification.email.outbox.waiting.oldest.age` | Seconds since the oldest email not sent yet was queued. Alert when it stays above 300 for 5 minutes. |
| `notification.email.outbox.waiting` | Emails not sent yet and not given up on |
| `notification.email.outbox.sent` | Emails the server took |
| `notification.email.outbox.retries` | Failed attempts that will be tried again |
| `notification.email.outbox.given.up` | Emails the outbox stopped trying, tag `reason`: `rejected` or `no-attempts-left` |
| `notification.email.outbox.pauses` | Times sending stopped because the server could not be used |

The two `waiting` gauges are read from the database every 30 seconds (`backlog-check-interval`) and show `NaN`
until the first read after startup.

```shell
curl -s -H "Authorization: Bearer $ADMIN_TOKEN" \
  http://localhost:8080/actuator/metrics/notification.email.outbox.waiting.oldest.age | jq .measurements
```

Tests don't need this Mailpit. They start their own in Docker.

## Rate limits

Register, confirming a registration, login, refresh, asking for a password reset and confirming one are rate limited
per IP, and register, login and asking for a password reset also per email (see `docs/api.md` for the numbers).

Try it with a wrong password. The first 10 attempts get 401, the 11th gets 429:

```shell
for i in $(seq 1 11); do
  curl -s -o /dev/null -w '%{http_code}\n' -X POST http://localhost:8080/api/v1/auth/login \
    -H 'Content-Type: application/json' \
    -d '{"email":"binay@example.com","password":"wrong-password"}'
done
```

See the 429 body and the `Retry-After` header (seconds until the next attempt is allowed):

```shell
curl -i -X POST http://localhost:8080/api/v1/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"email":"binay@example.com","password":"wrong-password"}'
```

This also blocks the right password for that email until `Retry-After` has passed. See the counters in Redis. Each
key ends with the window number (milliseconds since 1970 divided by the period), and email keys hold a SHA-256 hash,
never the address:

```shell
docker exec quick-commerce-redis redis-cli --scan --pattern 'identity:rate-limit:*'
docker exec quick-commerce-redis redis-cli get identity:rate-limit:login:email:<hash and window from the line above>
```

To start again locally, delete the counters:

```shell
docker exec quick-commerce-redis sh -c "redis-cli --scan --pattern 'identity:rate-limit:*' | xargs -r redis-cli del"
```

Without Redis the limits are off but login keeps working. Stop Redis, log in (200), then start Redis again:

```shell
docker stop quick-commerce-redis
curl -s -o /dev/null -w '%{http_code}\n' -X POST http://localhost:8080/api/v1/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"email":"binay@example.com","password":"long-enough"}'
docker start quick-commerce-redis
```

The server log shows one warning: `Redis call failed, letting auth requests through without a rate limit for the next PT5S`.

## Client IP behind a proxy

Rate limits and the sessions table use the caller's IP. Behind a load balancer every request comes from the load
balancer, so the server reads `X-Forwarded-For`, but only when the request came from a trusted proxy. Anyone else could
send a fake header. Tomcat walks the header from the right and takes the first address that is not a trusted proxy, so
addresses a client puts in front of the real entry are ignored.

`TRUSTED_PROXIES` is a Java regex matched against the connecting address. It defaults to `127.0.0.1` and `::1`. In
other environments set it to the load balancer's addresses, for example:

```shell
export TRUSTED_PROXIES='10\.0\.1\.\d{1,3}'
```

Try it locally. If you just tried the rate limits, delete the counters first (command above). curl connects from
localhost, which is trusted, so the session gets the address in the header:

```shell
curl -s -o /dev/null -w '%{http_code}\n' -X POST http://localhost:8080/api/v1/auth/login \
  -H 'Content-Type: application/json' \
  -H 'X-Forwarded-For: 198.51.100.1, 203.0.113.9' \
  -d '{"email":"binay@example.com","password":"long-enough"}'
docker exec quick-commerce-db psql -U quick_commerce -d quick_commerce \
  -c 'SELECT ip_address, created_at FROM identity.sessions ORDER BY created_at DESC LIMIT 1'
```

It prints `203.0.113.9`. To see the header ignored, stop the server (Ctrl+C), make localhost untrusted and start it
again in the same terminal:

```shell
export TRUSTED_PROXIES='10\.9\.9\.9'
mvn -pl quick-commerce-server spring-boot:run
```

Run the two commands above again. The session now gets `127.0.0.1` (or `0:0:0:0:0:0:0:1`). Go back to the default with
`unset TRUSTED_PROXIES` and restart the server.

## Rotate the signing key

Rotating replaces the RSA key that signs access tokens without logging anyone out. The server can hold more than one
key. Each key has an id (the token's `kid` header) and, except the first, a time when it starts signing (UTC):

- Before its start time the new key is already published at `/.well-known/jwks.json` and accepted, but new tokens are
  still signed with the old key.
- From its start time new tokens are signed with the new key. The old key stays published and accepted for 15 minutes
  30 seconds (the access token lifetime plus 30 seconds of clock skew), so the tokens it signed work until they expire.
- After that the old key is dropped from the set and its tokens are rejected, even while it is still configured.

Other services may cache the key set for 15 minutes, so outside local runs the start time must be at least 15 minutes
after every server instance has the new key. The server logs a warning when it is closer than that.

With one key, `IDENTITY_JWT_KEY_ID` and `IDENTITY_JWT_PRIVATE_KEY` are enough. With two, set the whole list with
numbered variables instead. Spring takes the list from one place only, so set every field of every key, and write the
names without dashes (`SIGNINGKEYS`, `KEYID`, `PRIVATEKEY`, `ACTIVEFROM`). With the dashes turned into underscores the
server stops at startup with `JWT private key must be a PKCS#8 PEM`.

Try it with a start time 3 minutes away. The server warns that this is less than 15 minutes, which is fine locally.

1. Generate the next key next to the first one:

```shell
SECRETS=~/.scaler-capstone/secrets
openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -out $SECRETS/jwt-private-2.pem
chmod 600 $SECRETS/jwt-private-2.pem
```

2. Stop the server (Ctrl+C). Then, in the same terminal, list both keys and start the server:

```shell
export IDENTITY_JWT_SIGNINGKEYS_0_KEYID=2026-11-key-1
export IDENTITY_JWT_SIGNINGKEYS_0_PRIVATEKEY="$(cat $SECRETS/jwt-private.pem)"
export IDENTITY_JWT_SIGNINGKEYS_1_KEYID=2026-11-key-2
export IDENTITY_JWT_SIGNINGKEYS_1_PRIVATEKEY="$(cat $SECRETS/jwt-private-2.pem)"
export IDENTITY_JWT_SIGNINGKEYS_1_ACTIVEFROM=$(date -u -v+3M +%Y-%m-%dT%H:%M:%SZ)
echo $IDENTITY_JWT_SIGNINGKEYS_1_ACTIVEFROM
mvn -pl quick-commerce-server spring-boot:run
```

The log shows `JWT signing key 2026-11-key-2 starts signing at <the time above>, less than PT15M from now` and
`Access tokens are signed with key 2026-11-key-1`.

3. In a second terminal, both keys are published:

```shell
curl -s http://localhost:8080/.well-known/jwks.json | jq '.keys[].kid'
```

It prints `"2026-11-key-1"` and `"2026-11-key-2"`.

4. Log in and read the `kid` in the token's header (the first part of the token, base64url JSON):

```shell
LOGIN=$(curl -s -X POST http://localhost:8080/api/v1/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"email":"binay@example.com","password":"long-enough"}')
OLD_TOKEN=$(echo "$LOGIN" | jq -r .accessToken)
OLD_REFRESH=$(echo "$LOGIN" | jq -r .refreshToken)
echo "$OLD_TOKEN" | jq -R 'split(".")[0] | gsub("-";"+") | gsub("_";"/") | @base64d | fromjson | .kid'
```

It prints `"2026-11-key-1"`.

5. Once the start time from step 2 has passed, log in again:

```shell
LOGIN=$(curl -s -X POST http://localhost:8080/api/v1/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"email":"binay@example.com","password":"long-enough"}')
TOKEN=$(echo "$LOGIN" | jq -r .accessToken)
echo "$TOKEN" | jq -R 'split(".")[0] | gsub("-";"+") | gsub("_";"/") | @base64d | fromjson | .kid'
```

It prints `"2026-11-key-2"`, and the server log shows
`Access tokens are now signed with key 2026-11-key-2 instead of 2026-11-key-1`.

6. The token from the old key still works next to the new one. Both print 200:

```shell
curl -s -o /dev/null -w '%{http_code}\n' -H "Authorization: Bearer $OLD_TOKEN" http://localhost:8080/actuator/metrics
curl -s -o /dev/null -w '%{http_code}\n' -H "Authorization: Bearer $TOKEN" http://localhost:8080/actuator/metrics
```

15 minutes 30 seconds after the start time, the command in step 3 prints only `"2026-11-key-2"`.

7. Finish by making the new key the only one. Stop the server, then in the same terminal:

```shell
unset IDENTITY_JWT_SIGNINGKEYS_0_KEYID IDENTITY_JWT_SIGNINGKEYS_0_PRIVATEKEY
unset IDENTITY_JWT_SIGNINGKEYS_1_KEYID IDENTITY_JWT_SIGNINGKEYS_1_PRIVATEKEY IDENTITY_JWT_SIGNINGKEYS_1_ACTIVEFROM
export IDENTITY_JWT_KEY_ID=2026-11-key-2
export IDENTITY_JWT_PRIVATE_KEY="$(cat $SECRETS/jwt-private-2.pem)"
mvn -pl quick-commerce-server spring-boot:run
```

The step 3 command prints only `"2026-11-key-2"`, and `$TOKEN` from step 5 still gets 200. Never give a new key an
old key's id: a service that cached the old key under that id would reject every new token with
`Invalid signature`. To keep this key, change the two lines in `~/.zshrc` and in the IntelliJ run configuration. To go
back to the usual setup instead, open a new terminal and start the server as in "Run the server".

8. If a private key ever leaks, do not wait for a start time. Configure only the new key as in step 7 and restart at
   once. Every token signed with the leaked key gets 401 straight away, and the apps get a new one from `/refresh`,
   because refresh tokens are random values kept hashed in Postgres and do not depend on the signing key. Nobody is
   logged out. With the server from step 7 running:

```shell
curl -s -i -H "Authorization: Bearer $OLD_TOKEN" http://localhost:8080/actuator/metrics | grep -i '^www-authenticate'
curl -s -X POST http://localhost:8080/api/v1/auth/refresh \
  -H 'Content-Type: application/json' \
  -d "{\"refreshToken\":\"$OLD_REFRESH\"}" | jq -r .accessToken \
  | jq -R 'split(".")[0] | gsub("-";"+") | gsub("_";"/") | @base64d | fromjson | .kid'
```

The first prints the 401 header, ending in `no matching key(s) found`, and the second `"2026-11-key-2"`.

In IntelliJ, add the five numbered variables as rows of the run configuration instead of the two single-key ones, with
each private key copied as one line (`tr -d '\n' < $SECRETS/jwt-private-2.pem | pbcopy`). Type the start time by hand,
for example `2026-11-26T10:30:00Z`.

In other environments the numbered variables come from the secrets manager. A rotation is two deploys: the first adds
the next key with a start time at least 15 minutes after the deploy finishes, and any deploy after the old key is
dropped removes it from the list. The server logs `JWT signing key <id> was dropped at <time> and can be removed from
the configuration` until it is.

## Run as one app or as three servers

The same code runs as one app or as three servers. `quick-commerce-server` is the main server and runs everything by
default. `search-server` (product search and its Elasticsearch index) and `tracking-server` (riders' locations and
customers following a delivery) are two more bootable modules. To run them next to it, start the main server with
those parts switched off, so each request and each Kafka message is handled in one place only:

| Variable on the main server | Default | Off means |
| --- | --- | --- |
| `SEARCH_ENABLED` | `true` | No search endpoints, no search-index consumer group, no index check or rebuild |
| `TRACKING_ENABLED` | `true` | No rider location endpoint, no order tracking endpoint, no rider-locations consumer group |

The split servers share the main server's Postgres, Redis, Kafka and Elasticsearch. They never migrate the database,
so start the main server first after any change that adds a migration. They check access tokens with the main server's
public keys (`IDENTITY_KEY_SET_URI`, default `http://localhost:8080/.well-known/jwks.json`) and see a logout at once,
through the same Redis keys and sessions table. They need no signing key.

Start the backing services and build the jars (from the repo root):

```shell
docker compose -f load-tests/compose.yaml up -d --wait
mvn -B -q install -DskipTests
```

Then, with the variables from "Run the server" set and `DB_PASSWORD=load-test`, one terminal per server:

```shell
SEARCH_ENABLED=false TRACKING_ENABLED=false java -jar quick-commerce-server/target/quick-commerce-server.jar
java -jar search-server/target/search-server.jar
java -jar tracking-server/target/tracking-server.jar
```

| Server | API port | Actuator port |
| --- | --- | --- |
| quick-commerce-server | 8080 | 8081 |
| search-server | 8090 | 8091 |
| tracking-server | 8092 | 8093 |

Clients talk to one address. `proxy/compose.yaml` starts nginx on port 8000, which sends each path to the server that
runs it, as the load balancer does in production:

```shell
docker compose -f proxy/compose.yaml up -d --wait
curl 'http://localhost:8000/api/v1/products/search?q=milk'
```

`PROXY_LAYOUT=one-app` sends everything to port 8080 instead, for the main server running everything. The servers see
nginx's Docker address as the caller, so add Docker's private range to the trusted proxies on all three servers before
starting them; otherwise every login through port 8000 counts against one IP:

```shell
export TRUSTED_PROXIES='127\.0\.0\.1|0:0:0:0:0:0:0:1|172\.(1[6-9]|2[0-9]|3[01])\.[0-9]+\.[0-9]+'
```

A path that reaches the wrong server is refused there: 401 without a token, 403 with one. The paths in
`proxy/split.conf` must change with the controllers each server runs.

## Run everything in Docker

`compose.yaml` at the repo root runs the whole backend in containers: the server images, Postgres, Redis, Kafka,
Elasticsearch, Mailpit and nginx on port 8000. Nothing else needs to run on the machine, and it uses its own Docker
project (`quick-commerce`) and volumes, so it never touches the containers from the sections above. Stop those first,
or at least anything on ports 8000, 8025, 8081, 8091 and 8093.

Create the secrets once. The script writes a database password, a JWT signing key, an OTP secret and a webhook secret
to `~/.scaler-capstone/docker-secrets` (folder 700, files 644) and keeps files that are already there:

```shell
docker/create-secrets.sh
```

The containers get each one as a file in `/run/secrets`, named after the variable it replaces (`DB_PASSWORD`,
`IDENTITY_JWT_PRIVATE_KEY`, `IDENTITY_OTP_SECRET`, `PAYMENT_WEBHOOK_SECRET`). The image reads that folder with
`SPRING_CONFIG_IMPORT=optional:configtree:/run/secrets/`, so the values are never environment variables and
`docker inspect` doesn't show them. Set `SECRETS_DIR` to keep them somewhere else.

Build the jars, then the images from them (the image copies the jar; it never compiles code):

```shell
mvn -B package -DskipTests
docker compose build
```

Start it as one app, which runs everything:

```shell
docker compose up -d --wait
curl -i http://localhost:8000/.well-known/jwks.json
```

or as three servers, with search and tracking in their own containers and nginx routing by path (`docker/split.env`
switches the profile, the two flags on the main server and the nginx layout):

```shell
docker compose --env-file docker/split.env up -d --wait
```

The first start takes about a minute: the main server waits for the other services to be healthy, runs Flyway, and
only then do the search and tracking servers start. `--wait` returns once every container is healthy.

| Address | What |
| --- | --- |
| http://localhost:8000 | The API, through nginx, in both layouts |
| http://localhost:8025 | Mailpit's inbox, for sign-up and password reset links |
| http://localhost:4173 | The live delivery demo, only with `--profile demo` (see "Watch a delivery live") |
| http://localhost:8081, 8091, 8093 | The servers' management ports, for `observability/compose.yaml`'s Prometheus |

The servers log ECS JSON to the console; `docker compose logs -f quick-commerce-server` follows them. For plain text,
start with `LOG_FORMAT= docker compose up -d --wait`. Swagger UI is on (`API_DOCS_ENABLED`, default `true` here) at http://localhost:8000/swagger-ui.html.

Run the Postman walkthroughs against it (empty database, so after a fresh start):

```shell
export PAYMENT_WEBHOOK_SECRET="$(cat ~/.scaler-capstone/docker-secrets/payment-webhook-secret)"
COMPOSE_FILE=../compose.yaml postman/run.sh --env-var baseUrl=http://localhost:8000
```

Stop and start again (data kept), or drop everything:

```shell
docker compose down
docker compose down -v
```

After a code change, run `mvn -B package -DskipTests` and `docker compose up -d --build --wait`. Instead of building,
CI's images can be pulled from GitHub Container Registry (after `docker login ghcr.io` with a token that can read
packages):

```shell
IMAGE_REGISTRY=ghcr.io/binay-dungdung IMAGE_TAG=main docker compose pull
IMAGE_REGISTRY=ghcr.io/binay-dungdung IMAGE_TAG=main docker compose up -d --wait
```

## Continuous integration

`.github/workflows/ci.yml` runs on every pull request and every push to main, in four steps:

| Job | What it does |
| --- | --- |
| Build and test | `mvn -B -ntp clean verify` on Java 17, the same command as below; the job summary has a table of tests per module, and the Surefire reports are kept when a test fails |
| Walkthroughs on Docker | Builds the images from those jars, starts `compose.yaml` as one app and, in a second run, as three servers, and runs the Postman walkthroughs through nginx; the server logs are kept when it fails |
| Production setup on Docker | Starts `deploy/compose.yaml` (Caddy, Postgres with WAL-G, the servers, monitoring) as one app and as three servers, and runs `deploy/test/run.sh`: HTTPS, walkthroughs, a rolling deploy, the restore drill and a point-in-time restore |
| Image | Builds each server's image and the `quick-commerce-postgres` image for amd64 and arm64; on main and on `v*` tags it pushes them to `ghcr.io/binay-dungdung/<image>` with an SBOM and provenance |

Image tags: `sha-<commit>` for every push, `main` and `latest` for main, and `1.2.3` and `1.2` for a `v1.2.3` tag.
A push to main only publishes images built from jars that passed the tests, the walkthroughs and the production setup run.
How to run these images on a server, with nightly backups and restores, is in [deployment.md](deployment.md).

Actions are pinned to commit SHAs, and `.github/dependabot.yml` opens weekly pull requests for new Maven
dependencies, actions, the Java base image and the images in the compose files. To make CI a merge gate, protect
main in the repo settings (Settings, Branches) and require the "Build and test", "Walkthroughs on Docker" and "Production setup on Docker" checks.

## Try the API with Postman

`postman/` has a Postman collection with every endpoint and twelve end-to-end walkthroughs, from an empty database to
a delivered order, a refunded payment and a deleted account. `postman/README.md` says how to start the server for
them and how to run them in the Postman app or with `postman/run.sh` (newman). `docs/walkthroughs.md` lists every
step and what it checks.

## Watch a delivery live

The live delivery demo is a small React app in its own repo,
[scaler-capstone-demo_quick-commerce](https://github.com/binay-dungdung/scaler-capstone-demo_quick-commerce): three
panels side by side, a customer, a store and a rider, that follow one order from placing to delivery through the live
update streams, with the rider moving on a map. Its README says how to run it; in short, with that repo cloned next to
this one:

```shell
docker compose --profile demo up -d --wait          # the stack above plus the demo's published image on port 4173
cd ../scaler-capstone-demo_quick-commerce && npm ci && npm run seed
open http://localhost:4173
```

The demo runs on its own origin and calls the API on another, so the servers must allow it: `CORS_ALLOWED_ORIGINS`
takes exact origins, comma-separated (no wildcards, no paths). `compose.yaml` sets it to the demo's two origins, 4173
for the container and 5173 for `npm run dev`. For a server started with `mvn spring-boot:run`, add
`CORS_ALLOWED_ORIGINS=http://localhost:5173` to its environment. Left unset, no other origin may call the API from a
browser. `DEMO_IMAGE` picks another image of the demo, such as one built locally.

## Run the tests

From the repo root, with Docker running. The tests start their own Postgres, Redis, Kafka, Elasticsearch and Mailpit,
so the containers above are not needed. CI runs the same command:

```shell
mvn -B clean verify
```

It ends with `BUILD SUCCESS`.

The same command writes a test coverage report with JaCoCo. Open
`quick-commerce-server/target/site/jacoco-aggregate/index.html` for the whole app, which counts the lines run by each
module's own tests and by the server's tests together. Each module also has a report of its own tests only in
`<module>/target/site/jacoco/index.html`. CI shows the totals in the job summary and keeps the whole-app report as the
`coverage-report` artifact for 7 days.
