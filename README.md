# scaler-capstone-backend_quick-commerce

[![CI](https://github.com/binay-dungdung/scaler-capstone-backend_quick-commerce/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/binay-dungdung/scaler-capstone-backend_quick-commerce/actions/workflows/ci.yml)

The backend of a quick commerce app, written in Java 17 and Spring Boot 3.5 for the Scaler backend capstone project.
Customers order groceries from the dark store nearest to them, the store picks and packs the order, and a rider brings
it to the door within minutes. Platform admins run the stores, the catalog and the staff accounts.

The live delivery demo, a small React app that shows a customer, a store and a rider working through one order in real
time, lives in its own repo: `scaler-capstone-demo_quick-commerce`.

## What it does

- Accounts with email and password or with a mobile number and an SMS code, one session per device, access and refresh
  tokens, logout on one device or all, password reset, account deletion, and roles for customers, store operators,
  riders, catalog admins and platform admins.
- Dark stores with a delivery radius and opening hours, and a check of which store delivers to a location right now.
- A catalog of categories and products, with search on Elasticsearch that forgives typos and knows synonyms, and falls
  back to Postgres full-text search when Elasticsearch is down.
- Stock per store, held at checkout so two customers can never buy the same last unit.
- A cart, checkout and orders, paid in cash on delivery or online through Razorpay or Stripe (test mode), with failover
  between gateways, webhooks, refunds and an expiry job for payments nobody finished.
- Riders with shifts, automatic assignment of packed orders, live rider locations and a delivery time estimate that
  takes the store's load into account.
- Live updates over server-sent events for customers, riders and store staff.
- Emails and SMS through outbox tables, an audit log of staff and account actions, and rate limits on every sign-in
  endpoint.
- Logs, metrics, dashboards and alerts, k6 load tests, a Postman collection with end-to-end walkthroughs, Docker images
  built in CI, and a production setup on one server with HTTPS and tested backups.

## Tech stack

| Area | What is used |
| --- | --- |
| Language and framework | Java 17, Spring Boot 3.5 (Web, Security, Data JPA, Kafka, Actuator), Lombok |
| Database | PostgreSQL 16, one schema per module, Flyway migrations |
| Cache and rate limits | Redis 7 |
| Events between modules | Apache Kafka 3.9, with a transactional outbox |
| Product search | Elasticsearch 8.18 |
| Auth | Spring Security resource server, JWT signed with RS256 (jjwt), BCrypt |
| Payments | Razorpay and Stripe in test mode, and a simulated gateway for local runs |
| Email and SMS | SMTP (Mailpit locally), Twilio |
| Observability | Micrometer, Prometheus, Grafana, Alertmanager, ECS JSON logs into Elasticsearch, Logstash and Kibana |
| Tests | JUnit 5, AssertJ, Mockito, Spring Boot Test, Testcontainers, JaCoCo for coverage, k6 for load, Postman and Newman |
| Build and delivery | Maven, Docker, GitHub Actions, GitHub Container Registry, Caddy, WAL-G |

## How the code is organised

The backend is a modular monolith: one Maven module per business area, all running in one Spring Boot app by default.
Each module keeps its tables in its own Postgres schema and lets other modules use it only through its `api` package.
[docs/architecture.md](docs/architecture.md) explains how the modules talk to each other and why the app is not split
into microservices yet.

| Folder | What is in it |
| --- | --- |
| `quick-commerce-server/` | The main Spring Boot app. Runs every module, owns the database migrations and the scheduled jobs |
| `search-server/`, `tracking-server/` | Two more bootable apps that run search and rider tracking on their own, when the backend is split |
| `shared/` | Code every module uses: money, ids, geo points, the event interface, error answers, rate limits, logging |
| `messaging/` | The outbox, the Kafka relay, handled-event records and dead letters |
| `notification/` | The email outbox and SMS sending |
| `identity/` | Accounts, logins, sessions, tokens, roles, password reset, SMS codes |
| `store-network/` | Dark stores, their opening hours and their store operators |
| `catalog/` | Categories and products |
| `search/` | The Elasticsearch index and product search |
| `inventory/` | Stock per store, holds for checkouts, the stock ledger |
| `cart/` | One cart per customer |
| `ordering/` | Checkouts, orders and order status |
| `payment/` | Online payments, gateways, webhooks and refunds |
| `delivery/` | Riders, shifts, deliveries, rider locations and delivery estimates |
| `live-updates/` | Server-sent event streams for orders, riders and stores |
| `audit/` | The audit log |
| `compose.yaml`, `docker/`, `Dockerfile` | The whole backend in Docker on a laptop |
| `proxy/` | nginx in front of the servers, routing each path to the server that runs it |
| `deploy/` | Production on one Linux server: Caddy, backups, restores, rolling deploys, monitoring |
| `observability/` | Prometheus, Grafana, Alertmanager and the ELK stack for local use |
| `load-tests/` | k6 load tests with seed data |
| `postman/` | The Postman collection and a script that runs the walkthroughs |
| `docs/` | Everything else worth reading, listed below |

## Run it

With Docker as the only thing installed, from the repo root:

```shell
docker/create-secrets.sh
mvn -B package -DskipTests
docker compose build
docker compose up -d --wait
curl -i http://localhost:8000/.well-known/jwks.json
```

The API is then on http://localhost:8000, Swagger UI on http://localhost:8000/swagger-ui.html and the inbox for sign-up
emails on http://localhost:8025. [docs/local-setup.md](docs/local-setup.md) covers this in detail, along with running
the server from IntelliJ, the payment gateways, the three-server layout and everything else you can set.

## Tests and coverage

```shell
mvn -B clean verify
```

This runs about 1,500 tests. They start their own Postgres, Redis, Kafka, Elasticsearch and Mailpit with Testcontainers,
so Docker must be running. The same command writes a JaCoCo coverage report:

| Report | What it covers |
| --- | --- |
| `quick-commerce-server/target/site/jacoco-aggregate/index.html` | The whole app: every module the main server runs, counting the lines run by each module's own tests and by the server's tests |
| `<module>/target/site/jacoco/index.html` | One module, counting only that module's own tests |

CI runs the same build on every push and pull request, then runs the Postman walkthroughs against the Docker images in
both layouts and tests the production setup.

## Docs

| File | What it covers |
| --- | --- |
| [docs/architecture.md](docs/architecture.md) | The modules, how they talk to each other, where data lives, one app or three servers, and why a modular monolith |
| [docs/diagrams](docs/diagrams/README.md) | Class, schema, sequence and deployment diagrams, the scripts that draw them, and the stock hold benchmark |
| [docs/modules.md](docs/modules.md) | Each module: its job, its tables, its endpoints, the events it sends and reads, and its jobs |
| [docs/microservices.md](docs/microservices.md) | How the modules would be split into services, in which order, and what has to be true before each step |
| [docs/api.md](docs/api.md) | Every endpoint with who may call it and its error codes |
| [docs/local-setup.md](docs/local-setup.md) | Running and configuring the backend on a laptop |
| [docs/walkthroughs.md](docs/walkthroughs.md) | End-to-end API walkthroughs, from sign-up to a delivered order |
| [docs/deployment.md](docs/deployment.md) | Production on one server, releases, backups and restores |
| [load-tests/README.md](load-tests/README.md) | Running the k6 load tests and reading the results |
| [postman/README.md](postman/README.md) | The Postman collection |
