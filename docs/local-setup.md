# Local setup

## JWT signing key

The app signs access tokens with an RSA private key. The key never goes in the repo.

Generate it once per machine:

```
mkdir -p ~/.scaler-capstone/secrets && cd ~/.scaler-capstone/secrets
openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -out jwt-private.pem
chmod 600 jwt-private.pem
```

Export it before starting the app (add it to `~/.zshrc` to keep it):

```
export IDENTITY_JWT_PRIVATE_KEY="$(cat ~/.scaler-capstone/secrets/jwt-private.pem)"
```

In IntelliJ, put the same variable in the run configuration's environment variables, because apps started from the Dock don't read `~/.zshrc`.

Tests don't need this key. They generate their own.

## Local Postgres

The app needs Postgres 16. Start one in Docker (pick your own password):

```
docker run -d --name quick-commerce-db \
  -e POSTGRES_DB=quick_commerce \
  -e POSTGRES_USER=pg-quick_commerce \
  -e POSTGRES_PASSWORD=pg-quick_commerce \
  -p 5432:5432 \
  -v quick-commerce-db:/var/lib/postgresql/data \
  postgres:16-alpine
```

Export the password before starting the app:

```
export DB_PASSWORD=pg-quick_commerce
```

`DB_URL` and `DB_USERNAME` default to `jdbc:postgresql://localhost:5432/quick_commerce` and `quick_commerce`. Set them only to use another database. The password has no default, so the app refuses to start without it.

Flyway creates the `identity` schema and its tables on the first start. Hibernate only checks that the tables match the entities and never changes them.

In IntelliJ, add `DB_PASSWORD` to the run configuration next to `IDENTITY_JWT_PRIVATE_KEY`.

Tests don't need this database. They start their own Postgres in Docker.