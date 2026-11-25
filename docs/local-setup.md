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