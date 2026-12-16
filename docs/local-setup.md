# Local setup

## JWT signing key

The app signs access tokens with an RSA private key. The key never goes in the repo.

Generate it once per machine:

```shell
mkdir -p ~/.scaler-capstone/secrets && cd ~/.scaler-capstone/secrets
openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -out jwt-private.pem
chmod 600 jwt-private.pem
```

Export it before starting the app (add it to `~/.zshrc` to keep it):

```shell
export IDENTITY_JWT_PRIVATE_KEY="$(cat ~/.scaler-capstone/secrets/jwt-private.pem)"
```

In IntelliJ, put the same variable in the run configuration's environment variables, because apps started from the Dock 
don't read `~/.zshrc`.

The key's id defaults to `2026-11-key-1`. Set `IDENTITY_JWT_KEY_ID` only after a key rotation (see "Rotate the
signing key" below).

Tests don't need this key. They generate their own.

## Local Postgres

The app needs Postgres 16. Start one in Docker (pick your own password):

```shell
docker run -d --name quick-commerce-db \
  -e POSTGRES_DB=quick_commerce \
  -e POSTGRES_USER=pg-quick_commerce \
  -e POSTGRES_PASSWORD=pg-quick_commerce \
  -p 5432:5432 \
  -v quick-commerce-db:/var/lib/postgresql/data \
  postgres:16-alpine
```

Export the password before starting the app:

```shell
export DB_PASSWORD=pg-quick_commerce
```

`DB_URL` and `DB_USERNAME` default to `jdbc:postgresql://localhost:5432/quick_commerce` and `quick_commerce`. Set them 
only to use another database. The password has no default, so the app refuses to start without it.

Flyway creates the `identity` and `storenetwork` schemas and their tables on the first start. Each schema is migrated
on its own, from `db/migration/<schema>`, and keeps its own history table, so `identity.flyway_schema_history` and
`storenetwork.flyway_schema_history` each list only their own migrations. Hibernate only checks that the tables match
the entities and never changes them.

In IntelliJ, add `DB_PASSWORD` to the run configuration next to `IDENTITY_JWT_PRIVATE_KEY`.

Tests don't need this database. They start their own Postgres in Docker.

## Local Redis

The app keeps a copy of each session's status in Redis, so the check on every request rarely needs Postgres. Start
Redis 7 in Docker:

```shell
docker run -d --name quick-commerce-redis \
      -p 127.0.0.1:6379:6379 \
      redis:7-alpine
```

It needs no volume, because Redis only holds a copy and the app rebuilds it from Postgres. The port is bound to
`127.0.0.1` because this Redis has no password.

`REDIS_HOST` and `REDIS_PORT` default to `localhost` and `6379`, so nothing needs to be set locally. In other
environments set `REDIS_HOST`, `REDIS_PORT`, `REDIS_PASSWORD` and `REDIS_SSL=true`.

To check it is up:
```shell
    docker exec quick-commerce-redis redis-cli ping
```

It prints `PONG`. After a login and one authenticated request, see what the app stored:
```shell
    docker exec quick-commerce-redis redis-cli --scan --pattern 'identity:session-status:*'
    docker exec quick-commerce-redis redis-cli ttl identity:session-status:<session id>
```

If Redis is stopped, the app keeps working and checks sessions in Postgres. It logs one warning every 5 seconds
while Redis is unreachable, and `/actuator/health` returns `DOWN` because it includes Redis. The
liveness and readiness probes stay `UP`.

Tests don't need this Redis. They start their own in Docker.

## Run the server

The app is the `quick-commerce-server` module (main class `com.binaydungdung.quickcommerce.QuickCommerceApplication`).
Start the Postgres and Redis containers first, then set the four variables in the same terminal:

```shell
export IDENTITY_JWT_PRIVATE_KEY="$(cat ~/Documents/workspaces/scaler/.scaler-capstone/secrets/jwt-private.pem)"
export DB_USERNAME=pg-quick_commerce
export DB_PASSWORD=pg-quick_commerce
export API_DOCS_ENABLED=true
export PAYMENT_WEBHOOK_SECRET="$(cat ~/Documents/workspaces/scaler/.scaler-capstone/secrets/payment-webhook-secret)"
export PAYMENT_SIMULATED_ENABLED=true
```

From the repo root:

```shell
mvn -q install -DskipTests
mvn -pl quick-commerce-server spring-boot:run
```

The first command puts `shared-domain` and `identity` in the local Maven repository, because running one module on its 
own picks up the other modules from there. Run it again after changing either of them.

From IntelliJ  One-time setup:

`File > Open`, pick the repo folder, and let IntelliJ load it as a Maven project.
`File > Project Structure > Project`: set the SDK to Java 17.
`Settings > Build, Execution, Deployment > Compiler > Annotation Processors`: tick Enable annotation processing (Lombok needs it).
Copy the private key as one line, since the environment variable field takes no line breaks. The app ignores the spaces 
and line breaks inside the key, so one line works:

```shell
tr -d '\n' < ~/Documents/workspaces/scaler/.scaler-capstone/secrets/jwt-private.pem | pbcopy
```

Open `quick-commerce-server/src/main/java/com/binaydungdung/quickcommerce/QuickCommerceApplication.java`, click the green 
run icon next to the class and choose Modify Run Configuration.
Check that the module (classpath) is quick-commerce-server and the JDK is 17.
Click the icon at the end of the Environment variables field and add five rows:

| Name | Value |
| --- | --- |
| IDENTITY_JWT_PRIVATE_KEY | paste the line from step 4 |
| DB_USERNAME | pg-quick_commerce |
| DB_PASSWORD | pg-quick_commerce |
| API_DOCS_ENABLED | true |
| PAYMENT_WEBHOOK_SECRET | the 64 hex characters from the payment-webhook-secret file |
| PAYMENT_SIMULATED_ENABLED | true |
Click OK. IntelliJ keeps these values in .idea/workspace.xml, which .gitignore already leaves out of git.

Each time: start the Postgres and Redis containers, then run or debug the QuickCommerceApplication configuration. IntelliJ builds 
shared-domain and identity itself, so mvn install is not needed here. The log ends with Started QuickCommerceApplication. 
Then use the curl checks below.

The server listens on port 8080. To check it is up:

```shell
curl http://localhost:8080/actuator/health
curl -i http://localhost:8080/.well-known/jwks.json
```

The first returns {"status":"UP"}, the second the public key set.

With API_DOCS_ENABLED=true, open http://localhost:8080/swagger-ui.html in a browser. Call login or register there,
copy the accessToken, click Authorize and paste it (without "Bearer ") to try logout. The raw document is at
http://localhost:8080/v3/api-docs. Without the variable, both paths return 404.

Stop the server with Ctrl+C, the database with docker stop quick-commerce-db and Redis with :

```shell 
docker stop quick-commerce-redis.
```

Next time, start them again with :
```shell
docker start quick-commerce-db quick-commerce-redis
```

The server deletes expired sessions and refresh tokens every hour (first run one hour after startup), keeping them
for 7 days after they stopped working. To watch it locally, start the server with a shorter interval and no history:

```shell
export IDENTITY_SESSIONS_CLEANUP_INTERVAL=PT10S
export IDENTITY_SESSIONS_CLEANUP_KEEPFOR=PT0S
```

The log shows `session cleanup deleted sessions=1 refreshTokens=0` after a logout. Unset both variables afterwards.
The session cap is `IDENTITY_SESSIONS_MAXACTIVEPERACCOUNT` (default 10). As with the key rotation variables, write
these without dashes.

## Razorpay in test mode (optional)

The simulated gateway takes new payments by default. To send them to Razorpay's test mode instead, keep the
keys in `~/Documents/workspaces/scaler/.scaler-capstone/secrets/` (razorpay-key-id, razorpay-key-secret,
razorpay-webhook-secret) and export:

```shell
export RAZORPAY_ENABLED=true
export PAYMENT_GATEWAY=RAZORPAY
export RAZORPAY_KEY_ID="$(cat ~/Documents/workspaces/scaler/.scaler-capstone/secrets/razorpay-key-id)"
export RAZORPAY_KEY_SECRET="$(cat ~/Documents/workspaces/scaler/.scaler-capstone/secrets/razorpay-key-secret)"
export RAZORPAY_WEBHOOK_SECRET="$(cat ~/Documents/workspaces/scaler/.scaler-capstone/secrets/razorpay-webhook-secret)"
```

Keep PAYMENT_SIMULATED_ENABLED=true while payments started on the simulated gateway are still pending, so the
expiry job can check them. With the same two keys exported, `mvn -pl payment test -Dtest=RazorpaySandboxTest`
calls Razorpay's real test API.

## Gateway failover (optional)

When the gateway for new payments does not answer in time, answers with an error, or has failed 5 times in a row in
the last 30 seconds, a new payment goes to the next gateway in `PAYMENT_FALLBACK_GATEWAYS` (a comma-separated list,
empty by default). A payment that already has a gateway order never moves. To try it on a laptop with Razorpay in
test mode, once online orders exist (Milestone 37), add:

```shell
export PAYMENT_FALLBACK_GATEWAYS=SIMULATED
```

then stop Razorpay from answering, for example by turning off Wi-Fi, and place an online order: the log shows
`Payment ... went to the fallback gateway SIMULATED`, and after 5 failures `RAZORPAY failed 5 times in a row; its
circuit is open for PT30S`. SIMULATED is refused as a fallback while any gateway uses live keys. In production the
list names real gateways only, for example `PAYMENT_GATEWAY=RAZORPAY` and `PAYMENT_FALLBACK_GATEWAYS=STRIPE`.

The gauge `payment.gateway.circuit_open` (tag `gateway`) is 1 while a gateway's calls are refused, and the counter
`payment.payments.started_on_fallback` (tag `gateway`) counts payments a fallback took. The circuit settings are
`PAYMENT_CIRCUITBREAKER_FAILURESTOOPEN` and `PAYMENT_CIRCUITBREAKER_OPENFOR`; as with the key rotation variables,
write these without dashes.

## Get an access token

Every endpoint except health, info, the public key set, register, confirming a registration, login, refresh, asking
for a password reset and confirming one needs an access token. Get one by registering once and then logging in.

Start the server with email logging at DEBUG, so the link is printed in the log (no email is really sent yet).
Emails go through an outbox table and are picked up within 2 seconds:

```shell
LOGGING_LEVEL_COM_BINAYDUNGDUNG_QUICKCOMMERCE_IDENTITY_EMAIL=DEBUG mvn -pl quick-commerce-server spring-boot:run
```
`
Register (answers 202 with no body every time; if the email already has an account, the log shows a "You already have a 
Quick Commerce account" email instead of a link):

```shell
curl -i -X POST http://localhost:8080/api/v1/auth/register \
-H 'Content-Type: application/json' \
-d '{"email":"binay@gmail1.com","password":"long-enough","displayName":"Binay"}'
```

Copy the part after #token= from the link in the log and confirm (answers 201 with a token pair):

```shell
curl -s -X POST http://localhost:8080/api/v1/auth/register/confirm \
-H 'Content-Type: application/json' \
-d '{"token":"PASTE_TOKEN"}'
```

The link in the log starts with http://localhost:3000/register/confirm, the page a web app will have. Set REGISTRATION_LINK_URL 
to change it.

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

Register stores its email in `identity.email_outbox` in the same transaction, and a job sends it every 2 seconds.
A sent email is deleted. A failed one is tried again after 30 seconds, then twice as long each time up to 30 minutes,
and after 8 attempts it is kept with `failed_at` set and its body erased. To watch an email wait, slow the job down:

```shell
IDENTITY_EMAIL_OUTBOX_INTERVAL=PT1M LOGGING_LEVEL_COM_BINAYDUNGDUNG_QUICKCOMMERCE_IDENTITY_EMAIL=DEBUG \
      mvn -pl quick-commerce-server spring-boot:run
```

Register, then look at the table before the minute is up:

```shell
docker exec quick-commerce-db psql -U pg-quick_commerce -d quick_commerce \
      -c 'SELECT recipient, subject, attempts, next_attempt_at, failed_at FROM identity.email_outbox'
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
psql -h localhost -U quick_commerce quick_commerce -c \
  "INSERT INTO identity.account_roles (account_id, role)
   SELECT id, 'PLATFORM_ADMIN' FROM identity.accounts WHERE email = 'binay@example.com';"
```

| Metric | What it shows |
| --- | --- |
| `identity.email.outbox.waiting.oldest.age` | Seconds since the oldest email not sent yet was queued. Alert when it stays above 300 for 5 minutes. |
| `identity.email.outbox.waiting` | Emails not sent yet and not given up on |
| `identity.email.outbox.sent` | Emails the server took |
| `identity.email.outbox.retries` | Failed attempts that will be tried again |
| `identity.email.outbox.given.up` | Emails the outbox stopped trying, tag `reason`: `rejected` or `no-attempts-left` |
| `identity.email.outbox.pauses` | Times sending stopped because the server could not be used |

The two `waiting` gauges are read from the database every 30 seconds (`backlog-check-interval`) and show `NaN`
until the first read after startup.

```shell
curl -s -H "Authorization: Bearer $ADMIN_TOKEN" \
  http://localhost:8080/actuator/metrics/identity.email.outbox.waiting.oldest.age | jq .measurements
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
docker exec quick-commerce-db psql -U pg-quick_commerce -d quick_commerce \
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
SECRETS=~/Documents/workspaces/scaler/.scaler-capstone/secrets
openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -out $SECRETS/jwt-private-2.pem
chmod 600 $SECRETS/jwt-private-2.pem
```

2. Stop the server (Ctrl+C) and run `mvn -q install -DskipTests` once, because `identity` changed. Then, in the same
   terminal, list both keys and start the server:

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