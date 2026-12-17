# Splitting into microservices

The backend runs as one app, or as three servers that share one database ([architecture.md](architecture.md) says why).
This document is the plan for going further: which services the modules would become, in which order, what each step has
to change, and what should be true before starting at all. None of it is built; it is written down so that the code
keeps the split possible and so that the first step is clear when it comes.

## When to split

Splitting costs a lot of work and makes every change that crosses two services slower to build and harder to test. It is
worth it when one of these is true, and not before:

- Teams get in each other's way. Several teams work on the backend and wait on each other's releases. A service per team
  lets each release on its own.
- One part needs its own machines. The load tests show the one app reaching the limits of a 4 vCPU machine at around 800
  requests per second, with the database as the next limit. When search or tracking traffic is what fills the machine,
  those parts should get machines of their own, so checkout keeps its capacity.
- One part's failures hurt the rest. If a bug or a slow dependency in one module keeps taking down checkout, that module
  belongs in its own process.
- One part has different rules. Payment is the usual example: keeping the gateway keys and the payment code in a small
  service limits what a security review has to look at.

The Grafana dashboards already show request rates, latency and errors, and the load tests can be run again at any time,
so these questions can be answered with numbers rather than guesses.

## What already helps

Much of what a split needs is already in place:

| Already there | Why it matters for a split |
| --- | --- |
| One schema per module, no foreign keys between schemas, no module reading another's tables | Each schema can move to its own database as it is |
| Modules use each other only through their `api` package | Each `api` is the list of calls that become HTTP endpoints or events |
| Events go through a transactional outbox to Kafka | Services can tell each other about changes without losing or inventing any |
| Consumers handle duplicates (handled-event records, versions, upserts) | Moving a consumer to another service changes nothing about its correctness |
| Order events carry the whole order | Other services can keep their own copy of what they need without calling back |
| Access tokens are checked against a public key set | Any service can check a token without calling identity |
| Search and tracking already run as their own servers, behind one address | Routing by path and deploying servers in order are already tested |
| Trace ids travel in Kafka headers and every log line | A request can be followed across services from day one |

What is still shared, and has to go before a service is really on its own: the one database (the split servers read the
main server's tables through the modules' code), the transactions that span modules, and the listener interfaces that
run inside another module's transaction.

## The services

| Service | Modules | Owns |
| --- | --- | --- |
| identity | identity | accounts, sessions, roles, signing keys |
| notification | notification | outgoing email and SMS |
| audit | audit | the audit log |
| catalog | catalog, store-network | products, categories, stores and their opening hours |
| search | search | the search index |
| tracking | delivery's location and tracking parts, live-updates | rider locations, open streams |
| delivery | the rest of delivery | riders, shifts, deliveries, assignment |
| payment | payment | payments, refunds, gateway keys |
| orders | ordering, cart, inventory | carts, checkouts, orders, stock |

Catalog and store-network go together because both are reference data that changes rarely and is read everywhere.
Ordering, cart and inventory stay together because a checkout changes all three at once; see the last step.

## The order

Each step starts with the parts that have the fewest calls into them and that other parts only read from. After each
step the system runs as before, so the work can stop at any step.

### 1. Audit and notification

Audit already gets everything from Kafka (`audit.records`) and nothing calls it except the admin endpoint. It needs its
own database and its own deploy, and nothing else changes.

Notification is called in the caller's transaction today (`EmailOutbox` writes to `notification.email_outbox`). As a
service, the callers would publish an event instead, such as "email this account about this order", through their own
outbox, and notification would read it and queue the email. Callers then no longer need the email address either:
notification keeps a copy of each account's contact details from identity's events.

### 2. Search

Search already runs as `search-server`. To be on its own it has to stop reading catalog and inventory tables:

- A full rebuild of the index reads every product and its stock. Catalog and orders would offer paged read endpoints for
  this, or keep `catalog.product-events` and `inventory.stock-events` as compacted topics (the latest message per key
  kept forever) so search can rebuild by reading them from the start.
- The Postgres fallback while Elasticsearch is down moves to catalog: search answers 503 and the client or the gateway
  falls back to catalog's own search endpoint.

### 3. Tracking

Tracking already runs as `tracking-server`. Today it reads deliveries, orders and store operators from the shared
database for the first snapshot of a stream and for who may follow what. As a service it keeps its own copy of those,
built from `ordering.order-events` and `delivery.delivery-events`, which already carry what it needs. Riders' last
points move to its own store (Redis is enough, since a point is worthless after a minute).

### 4. Identity

Token checks already work without identity. Two things still reach into it:

- Logged-out sessions. Other servers check the sessions table when Redis has no answer. As a service, they would read
  only the Redis keys identity writes, and treat a missing answer as "still active" for at most the 15 minutes an access
  token lives, or ask identity over HTTP with a short timeout.
- Listeners. `RoleListener` and `AccountDeletionListener` run inside identity's transaction. Role changes become events
  (`identity.account-events` already carries `AccountRegistered` and `AccountDeleted`). Account deletion is harder,
  because orders and delivery can refuse it (open order, rider on a delivery). It becomes a short flow: identity marks
  the account as being deleted, asks orders and delivery over HTTP whether anything blocks it, then deletes and
  publishes `AccountDeleted`, and each service removes its own data when it reads that event.

### 5. Catalog

Catalog and store-network are read by almost every other module. Each reader either calls catalog over HTTP with a cache
(products change rarely, and the public answers can already be cached for 60 seconds), or keeps a copy of what it needs
from `catalog.product-events` and a new store events topic. Orders needs prices and limits at checkout, so it keeps its
own copy and checks it is recent; checkout must never depend on catalog being up.

### 6. Delivery

Delivery hooks into ordering in two places today:

- It implements `OrderStatusListener` to start a delivery when an order is PACKED. As a service it reads
  `ordering.order-events` instead. The delivery then starts a moment later, which riders will not notice.
- It implements `DeliveryEstimator`, which checkout calls for the delivery time and to refuse orders when a store is too
  busy. This becomes an HTTP call with a short timeout. Checkout already works without an estimator (no time shown, no
  store busy), so that is the fallback when delivery is slow.

The rider's moves (picked up, delivered) change the order's status through `OrderService` today. They become calls to an
orders endpoint for the rider, or delivery events that orders reads; the endpoint is simpler and keeps the rider's
answer immediate.

### 7. Payment

Today the order and its payment are created in one transaction, and the payment confirms or cancels the order through
`PaymentListener` in its own transaction. Split up:

- Orders saves the order as PAYMENT_PENDING and then calls payment to create the payment, with the order id as the
  idempotency key, so a repeated call returns the same payment. If that call fails, orders tries again; if it never
  succeeds, the order is cancelled when its time to pay runs out, as it is now.
- `PaymentListener` becomes events: "payment paid" and "payment expired", read by orders, which confirms or cancels the
  order. A payment that arrives for an order that was cancelled in between is refunded, which payment already does for
  late captures.
- A customer cancelling a paid order publishes an event that payment reads to start the refund.

The customer now sees states that were impossible before, such as an order waiting a second for its payment to exist, so
the apps and the order status have to allow for them.

### 8. Orders, cart and inventory, last or never

A checkout holds stock and creates the checkout in one transaction, and packing an order takes its stock out of the
store in the same transaction as the status change. Splitting inventory from ordering turns both into calls between
services. The hold already has the piece a split needs: stock held for a checkout is given back by `ReservationExpiry`
when nobody orders within 10 minutes. So orders would call inventory to hold stock with the checkout id as the key, and
if the checkout itself then fails to save, the hold simply runs out.

Even so, the reason to do this would have to be strong, because checkout is where a customer feels every extra
millisecond and every new kind of failure. The likely answer is to keep these three together as one service.

## What every step needs

- Its own database. Each schema moves as it is: copy it with `pg_dump --schema`, or with logical replication to move it
  with no downtime, then point the service at the new database. Backups are set up per database.
- Its own build, image and deploy. The repo can stay one repo with one Maven module per service, and CI builds and
  deploys each image only when its code changed.
- Contracts that can change safely. Events and HTTP bodies only gain fields; a field is removed only after every reader
  has stopped using it. Each service's tests check the events it reads against examples from the publisher.
- Timeouts, retries and a fallback on every call. The payment gateway code already shows the pattern: a short timeout,
  an idempotency key so a retry is safe, and a circuit breaker that stops calling a service that keeps failing.
- Metrics, dashboards and alerts per service, which the current setup already tags by application.

## What does not change

The clients keep one address, because Caddy (or nginx) keeps routing by path as it does for the three servers today. The
API paths and the error format stay the same. The `shared` module becomes a small library each service depends on, with
the same rule as now: only code with no business area of its own goes there.
