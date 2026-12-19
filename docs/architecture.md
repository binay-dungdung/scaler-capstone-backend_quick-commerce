# Architecture

How the Quick Commerce backend is put together: the modules, how they call each other, where each piece of data lives,
how the same code runs as one app or as three servers, and why it is a modular monolith for now. Each module is
described on its own in [modules.md](modules.md), and [microservices.md](microservices.md) covers how it would be split
further. [diagrams/](diagrams/README.md) has the class, schema, sequence and deployment diagrams.

## The big picture

```
                     Clients (customer app, store app, rider app, admin tools)
                                            |
                                  nginx or Caddy (HTTPS)
                                            |
           +--------------------------------+--------------------------------+
           |                                |                                |
 quick-commerce-server               search-server *                  tracking-server *
 every module by default             product search                   rider locations,
                                                                      live updates
           |                                |                                |
           +--------------------------------+--------------------------------+
                                            |
        +------------------+----------------+-----------------+------------------+
        |                  |                                  |                  |
    Postgres             Redis                              Kafka          Elasticsearch
  one schema per      sessions and                    events between      product search
     module           rate limits                    modules, fed from       index
                                                        the outbox

 * only when the backend runs as three servers; otherwise the main server runs these parts too
```

All the business code lives in feature modules, one Maven module per business area. `quick-commerce-server` is the
Spring Boot app that puts them together. It owns nothing of its own apart from wiring: security, Kafka topics, the
scheduler, the actuator and the tests that run the whole app.

## Modules

| Module | Job | Uses the `api` of |
| --- | --- | --- |
| `shared` | Money, ids, geo points, mobile numbers, the event interface, error answers, rate limits, request logs, Flyway per schema | (nothing) |
| `messaging` | Outbox, Kafka relay, handled-event records, dead letters, job leases | shared |
| `notification` | Email outbox and SMS sending | shared |
| `identity` | Accounts, logins, sessions, tokens, roles, SMS codes | notification |
| `store-network` | Dark stores, opening hours, who delivers where, store operators | identity |
| `catalog` | Categories and products | (nothing) |
| `inventory` | Stock per store, holds for checkouts, the stock ledger | catalog, identity, store-network |
| `cart` | One cart per customer | catalog, identity, inventory, store-network |
| `payment` | Online payments, gateways, webhooks, refunds | identity |
| `ordering` | Checkouts, orders, order status, order emails | cart, catalog, identity, inventory, messaging, payment, store-network |
| `delivery` | Riders, shifts, deliveries, rider locations, delivery estimates | identity, messaging, ordering, store-network |
| `live-updates` | Server-sent event streams | delivery, identity, messaging, ordering, store-network |
| `search` | Elasticsearch index and product search | catalog, inventory, messaging, store-network |
| `audit` | The audit log | messaging |

Every module also depends on `shared`. Most also depend on `messaging` at runtime, because publishing an event goes
through the `DomainEventPublisher` interface in `shared` and the messaging module implements it.

The arrows only point one way. Maven refuses a cycle between modules, so a module low in the list, such as `identity`,
cannot call `ordering` directly. When a lower module needs to tell a higher one about something, it offers a listener
interface instead (see below).

### Inside a module

Each module is split first by feature where it has more than one (identity has `account`, `login`, `token`,
`registration`, `passwordreset`, `otp`, `mobilenumber` and a few more), then by layer:

| Package | What goes in it |
| --- | --- |
| `api` | What other modules may use: service interfaces, the records they take and return, events, listener interfaces |
| `controllers` | REST controllers; they turn a request into a call to a service and the result into a response |
| `dtos` | Request and response bodies, with the validation annotations |
| `services` | The service implementations (`DefaultXService`), scheduled jobs and listeners |
| `repositories` | Spring Data JPA repositories |
| `models` | JPA entities, which are also the objects that hold the business rules |
| `configs` | Spring configuration and `@ConfigurationProperties` records |
| `exceptions` | Exceptions the module throws and how they map to error answers |
| `events` | Kafka consumers and the code that turns changes into events |

A request goes controller, service, repository and back. Entities never leave the service: it returns records from
`api`, and `open-in-view` is off, so a controller cannot load anything lazily by accident. Entities have no setters;
they change through named methods such as `order.moveTo(...)`, which check the rule before changing anything. Ids are
UUIDs that the code assigns when it creates the entity, so an id is known before the row is saved.

The only things one module takes from another are the types in that module's `api` package. Maven makes sure a module
can only see the modules it declares; that it uses only their `api` package is a convention the code follows, which no
tool checks yet.

## How the modules talk

There are three ways, picked by one question: does the caller need the other module's answer, or its change saved in the
same transaction?

### 1. Direct calls

When the answer is needed now, a module calls a service interface from the other module's `api`, in the same thread and
usually the same database transaction. Some examples:

- At checkout, ordering asks store-network which store serves the address, cart for the items, and inventory to hold the
  stock. The checkout row and the stock hold are saved in one transaction, so a checkout never exists without its stock,
  or the other way round.
- When an online order is placed, ordering asks payment to create the payment in the same transaction as the order. The
  call to the gateway happens after that transaction commits, so a slow gateway never holds a database lock.
- Inventory and the admin endpoints of ordering and delivery ask store-network whether the caller runs that store.

### 2. Listener interfaces

When a lower module has to let a higher one react, and the reaction must be saved together with the change, the lower
module defines a listener interface in its `api` and the higher module implements it. The listener runs inside the
caller's transaction, so both changes are saved or neither is.

| Interface | Defined by | Implemented by | When it is called |
| --- | --- | --- | --- |
| `PaymentListener` | payment | ordering | The gateway says the customer paid (the order becomes CONFIRMED) or the payment ran out of time (the order is cancelled) |
| `OrderStatusListener` | ordering | delivery, ordering | An order is placed or moves; delivery starts a delivery when an order is PACKED, and ordering writes the order event to the outbox |
| `DeliveryEstimator` | ordering | delivery | At checkout, to promise a delivery time and to refuse orders when a store has more than its riders can deliver |
| `RoleListener` | identity | store-network, delivery | A role is taken away; the store operator loses their stores, the rider is removed from their store |
| `AccountDeletionListener` | identity | ordering, cart, delivery | An account is deleted; each module may refuse (open order, rider on a delivery) and removes or blanks what it keeps |

### 3. Events on Kafka

When something else should react later, and that reaction may fail or run on another server without undoing the change,
the module publishes an event. Each event is a Java record in the publisher's `api` package with its topic name and its
key.

| Topic | Published by | Key | Read by (consumer group) |
| --- | --- | --- | --- |
| `identity.account-events` | identity: account registered, account deleted | account id | nobody yet; kept for services that need to know |
| `catalog.product-events` | catalog: product added or changed | product id | search (`search-index`) |
| `inventory.stock-events` | inventory: a product came into or ran out of stock at a store | product id | search (`search-index`) |
| `ordering.order-events` | ordering: order status changed, with the whole order | order id | ordering (`order-emails`), live-updates |
| `payment.refund-events` | payment: refund reached the customer | order id | ordering (`order-emails`) |
| `delivery.delivery-events` | delivery: delivery waiting, assigned, given back, picked up, delivered | order id | live-updates |
| `delivery.rider-locations` | delivery: a rider's location | rider id | delivery (`rider-locations`), live-updates |
| `audit.records` | identity, store-network, catalog, inventory, ordering, payment, delivery | target type and id | audit (`audit-log`) |

Topics have 3 partitions and keep messages for 7 days (rider locations for 1 day). The key decides the partition, so all
events about one order are read in the order they were written.

#### The outbox

An event must go out if and only if the change it describes was saved. Sending to Kafka inside a database transaction
cannot promise that: the send may succeed and the transaction roll back, or the other way round. So a module never sends
to Kafka itself. It calls `DomainEventPublisher.publish(event)`, and the messaging module writes the event as a row in
`messaging.outbox_events` in the same transaction as the change.

The `OutboxRelay` job then reads waiting rows in the order they were written and sends them to Kafka. Every instance of
the main server runs the job, but only the one holding the `outbox-relay` row in `messaging.job_leases` sends, so events
keep their order. A row is marked sent once Kafka confirms it. If the instance stops between the two, the next holder
sends the row again, so delivery is at least once and every consumer has to cope with seeing an event twice. Sent rows
are deleted after a while by `OutboxCleanup`, and `OutboxBacklog` reports how many rows wait and for how long, which an
alert watches. Each row also carries the trace id of the request that wrote it, so the consumer's log lines share the
request's trace.

#### Consumers

Each consumer copes with duplicates in the way that fits it:

- `order-emails` records each event id in `messaging.processed_events` in the same transaction as the email it queues,
  and skips an id it has seen.
- `search-index` writes documents with the product and stock versions, and Elasticsearch ignores a write that is not
  newer.
- `rider-locations` only keeps a point that is newer than the one it has.
- `audit-log` inserts each record with its own id as part of the primary key and ignores a conflict.
- `live-updates` only passes events on to open streams. Each server reads every event in its own group, starting from
  the newest, because each server holds its own streams.

A message that keeps failing goes through the group's retry topics, a few seconds and then longer apart, while the
partition moves on. After the last try it lands in the group's dead-letter topic, and the messaging module keeps it in
`messaging.dead_letters`. A platform admin can list those messages and send one back to its topic once the cause is
fixed (`/api/v1/admin/dead-letters`). Rider locations skip all this: a failed point is dropped, because a newer one
arrives within seconds.

#### Rider locations go straight to Kafka

Riders send their location every few seconds, so writing each point to the outbox first would make the outbox the
busiest table in the database for data that is worthless a few seconds later. These points go straight to Kafka through
`DirectEventPublisher`, which waits briefly for Kafka to take the point. When Kafka does not, the point is written to
the riders table directly, so customers still see the rider move.

## Where data lives

| Store | What it holds | If it is lost |
| --- | --- | --- |
| PostgreSQL | Everything that matters: accounts, stores, products, stock, carts, orders, payments, deliveries, the outbox, the audit log | Restored from backup; the only store that is backed up |
| Redis | Whether each session is still active (a cache of the sessions table), rate limit counters | Rebuilt as requests come in; while Redis is down, session checks go to the database and rate limits let requests through |
| Kafka | Events between modules, for 7 days | Unsent events are still in the outbox; after a restore, the outbox of the last hour is sent again |
| Elasticsearch | The product search index | Rebuilt from Postgres; while it is down, search falls back to Postgres full-text search |

There is one database with one schema per module: `identity`, `storenetwork`, `catalog`, `inventory`, `cart`,
`ordering`, `payment`, `delivery`, `notification`, `messaging` and `audit`. Each module's Flyway migrations are in
`src/main/resources/db/migration/<schema>` and run against that schema only, with their own history table there.
Hibernate only checks that the tables match the entities (`ddl-auto: validate`); it never changes them.

No module reads or writes another module's tables. There are no foreign keys between schemas either: an order keeps the
store id and product ids, not a reference into another schema. What a module needs from another, it asks for through
that module's `api`.

The one thing the modules do share is the transaction. Because every schema is in the same database, a checkout can save
its row in `ordering` and hold stock in `inventory` in one transaction, and a payment and its order are confirmed
together. This is the main reason the app is not split, and the main thing a split would have to replace (see
[microservices.md](microservices.md)).

Rows that are locked together are always locked in the same order (for example the payment before its order, and the
rider before the delivery before the order), so two transactions never wait on each other forever.

## Security

Every request outside the public endpoints carries an access token: a JWT signed with RS256, valid for 15 minutes. Its
`sid` claim names the session (one per device). Each request checks the signature against the public keys at
`/.well-known/jwks.json`, then checks that the session has not been logged out, using Redis and falling back to the
sessions table. That is how logging out on one device takes effect at once, without waiting for the token to expire.
Roles come from the token and are checked per endpoint in each server's `SecurityConfiguration`; whether a store
operator runs a given store is checked in the service.

The split servers check tokens the same way, with the main server's key set and the same Redis keys and sessions table,
so they need no signing key.

## One app or three servers

The same code runs in two layouts.

| Layout | What runs |
| --- | --- |
| One app (the default) | `quick-commerce-server` runs every module |
| Three servers | `quick-commerce-server` runs everything except search and tracking; `search-server` runs product search and its index; `tracking-server` runs rider locations, order tracking and the live update streams |

Search and tracking were picked because they are the two parts whose load is unlike the rest. Search is read-heavy and
leans on Elasticsearch. Tracking gets a location from every rider every few seconds and holds a long-lived connection
for every customer watching an order. Both can be scaled or restarted without touching checkout and payment.

The main server switches those parts off with `SEARCH_ENABLED=false` and `TRACKING_ENABLED=false`, so each request and
each Kafka message is handled in one place only. The two smaller servers list by name every class they run. They share
the main server's Postgres, Redis, Kafka and Elasticsearch, and never migrate the database, so the main server is always
deployed first. nginx locally (`proxy/split.conf`) and Caddy in production send each path to the server that runs it, so
clients see one address in both layouts.

Running both layouts under the same k6 load on one 4 vCPU machine gave these results. At normal load both layouts
answered within the same few milliseconds, and the three servers used about 12% more CPU and 1.2 GB more memory. Both
layouts topped out at around 800 requests per second, because the machine's CPU and the one database were the limit, not
the app. Under heavy overload the split layout kept search and rider locations fast (around 100 ms at the 95th
percentile against about 2 seconds in one app), because a flood of checkouts could no longer slow them down. On one
machine that is the only gain; with each server on its own machine it would also be the way to scale search or tracking
on their own. So one app is the default, and the split is ready for when the load calls for it.

## Why a modular monolith for now

The backend could have been microservices from the start. It is not, for these reasons:

- Checkout, stock, orders and payments have to change together. In one database that is one transaction. Across services
  it becomes a saga: a chain of local steps, each with another step that undoes it, something that drives the chain,
  and states in between that customers can see (an order that exists but whose stock is not held yet). That is a lot of
  code and a lot of new ways to fail, for no gain at this size.
- Separate services pay off when separate teams need to release on their own. One developer gains nothing from that and
  pays for it with many builds, versions and deployments to keep in step.
- Every service needs its own deployment, health checks, dashboards, alerts and on-call knowledge. One app on one
  server, with tested backups, is something one person can run well.
- A call between modules is a method call. Between services, it is a network hop that can be slow or fail, and every
  such call needs a timeout, retries and a fallback.
- The load does not need it yet. The load tests above show one app reaching the limits of the machine and the database
  before the app itself, and the split only helps once the parts run on separate machines.

The monolith is built so that splitting it later stays possible:

- Modules have firm edges: their own schema, no shared tables, and only their `api` package for others to use. The edges
  a split would cut along already exist.
- Events go through Kafka with an outbox, as they would between services. The consumers already cope with duplicates and
  late events, so moving a consumer to another server only means moving its code.
- Search and tracking already run as their own servers when asked to, which proved the approach on the two parts most
  likely to move first.

There is a price: a bad release of any module means a release of the whole app; a bug that eats memory or threads in one
module slows every module on that server; and all modules scale together. The rolling deploys, the metrics and alerts,
and the three-server layout soften these but do not remove them. [microservices.md](microservices.md) says when that
trade would be worth revisiting and how the split would go.
