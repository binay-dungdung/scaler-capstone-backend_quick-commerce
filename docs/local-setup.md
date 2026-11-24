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

In IntelliJ, put the same variable in the run configuration's environment variables, because apps started from the Dock 
don't read `~/.zshrc`.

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

`DB_URL` and `DB_USERNAME` default to `jdbc:postgresql://localhost:5432/quick_commerce` and `quick_commerce`. Set them 
only to use another database. The password has no default, so the app refuses to start without it.

Flyway creates the `identity` schema and its tables on the first start. Hibernate only checks that the tables match the 
entities and never changes them.

In IntelliJ, add `DB_PASSWORD` to the run configuration next to `IDENTITY_JWT_PRIVATE_KEY`.

Tests don't need this database. They start their own Postgres in Docker.

## Run the server

The app is the `quick-commerce-server` module (main class `com.binaydungdung.quickcommerce.QuickCommerceApplication`). 
Start the Postgres container first, then set the three variables in the same terminal:

```
export IDENTITY_JWT_PRIVATE_KEY="$(cat ~/Documents/workspaces/scaler/.scaler-capstone/secrets/jwt-private.pem)"
export DB_USERNAME=pg-quick_commerce
export DB_PASSWORD=pg-quick_commerce
```

From the repo root:

```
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
```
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

Each time: start the Postgres container, then run or debug the QuickCommerceApplication configuration. IntelliJ builds 
shared-domain and identity itself, so mvn install is not needed here. The log ends with Started QuickCommerceApplication. 
Then use the curl checks below.

The server listens on port 8080. To check it is up:

```
curl http://localhost:8080/actuator/health
curl -i http://localhost:8080/.well-known/jwks.json
```

The first returns {"status":"UP"}, the second the public key set. Stop the server with Ctrl+C and the database with docker stop quick-commerce-db.