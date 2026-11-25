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

Flyway creates the `identity` schema and its tables on the first start. Hibernate only checks that the tables match the 
entities and never changes them.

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
Start the Postgres and Redis containers first, then set the three variables in the same terminal:

```shell
export IDENTITY_JWT_PRIVATE_KEY="$(cat ~/Documents/workspaces/scaler/.scaler-capstone/secrets/jwt-private.pem)"
export DB_USERNAME=pg-quick_commerce
export DB_PASSWORD=pg-quick_commerce
```

From the repo root:

```shell
mvn -q install -DskipTests
mvn -pl quick-commerce-server spring-boot:run
```

The first command puts `shared-domain` and `identity` in the local Maven repository, because running one module on its 
own picks up the other modules from there. Run it again after changing either of them.

From IntelliJ
One-time setup:

File > Open, pick the repo folder, and let IntelliJ load it as a Maven project.
File > Project Structure > Project: set the SDK to Java 17.
Settings > Build, Execution, Deployment > Compiler > Annotation Processors: tick Enable annotation processing (Lombok needs it).
Copy the private key as one line, since the environment variable field takes no line breaks. The app ignores the spaces 
and line breaks inside the key, so one line works:
```shell
tr -d '\n' < ~/Documents/workspaces/scaler/.scaler-capstone/secrets/jwt-private.pem | pbcopy
```

Open quick-commerce-server/src/main/java/com/binaydungdung/quickcommerce/QuickCommerceApplication.java, click the green 
run icon next to the class and choose Modify Run Configuration.
Check that the module (classpath) is quick-commerce-server and the JDK is 17.
Click the icon at the end of the Environment variables field and add three rows:
| --- | --- |
| Name |	Value |
| IDENTITY_JWT_PRIVATE_KEY |	paste the line from step 4 |
| DB_USERNAME |	pg-quick_commerce |
| DB_PASSWORD |	pg-quick_commerce |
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

Stop the server with Ctrl+C, the database with docker stop quick-commerce-db and Redis with :

```shell 
docker stop quick-commerce-redis.
```

Next time, start them again with :
```shell
docker start quick-commerce-db quick-commerce-redis
```

## Get an access token

Every endpoint except health, info, the public key set, register, login and refresh needs an access token. Get one by
registering once and then logging in. These commands use `jq`, which ships with macOS 15. Without it, copy the
values from the JSON by hand.

Register (only once; later runs answer 409 because the email is taken):

```shell
curl -s -X POST http://localhost:8080/api/v1/auth/register \
  -H 'Content-Type: application/json' \
  -d '{"email":"binay@example.com","password":"long-enough","displayName":"Binay"}'
```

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

## Rate limits

Register, login and refresh are rate limited per IP and per email (see `docs/api.md` for the numbers). The counts live
in Redis, so every server instance shares them. If Redis is down, requests go ahead without a limit and the app logs
one warning every 5 seconds.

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

## Run the tests

From the repo root, with Docker running. The tests start their own Postgres and Redis, so the containers above are not
needed:

```shell
mvn -B clean verify
```

It ends with `BUILD SUCCESS`.