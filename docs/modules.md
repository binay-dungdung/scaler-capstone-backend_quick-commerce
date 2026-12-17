# Modules

One section per Maven module: what it is for, the tables it owns, its endpoints, the events it sends and reads, the
other modules it calls, and the jobs it runs. [architecture.md](architecture.md) explains how the modules fit together;
[api.md](api.md) has every endpoint with who may call it and its error codes.

Every job listed below runs on every instance of the main server. Jobs that work through rows claim them with `SELECT
... FOR UPDATE SKIP LOCKED`, so two instances never do the same row twice. Jobs that must run in one place only, such as
the outbox relay, hold a lease row in `messaging.job_leases`.

## shared

Code every module uses, with no business area of its own and no tables.

| Package | What is in it |
| --- | --- |
| `shared.domain` | `Money` (rupees, two decimals), `GeoPoint` and distances, `MobileNumber` (E.164), `Identifier` for typed ids, `Result` for outcomes that are not exceptions, and `DomainEvent` with `DomainEventPublisher` |
| `shared.persistence` | `NewEntityTracking` (lets JPA insert entities whose id the code already set), and the Flyway setup that migrates each schema on its own |
| `shared.web` | The error answer format (RFC 9457 problem details with a `code`), the exception handler, CORS, OpenAPI setup |
| `shared.ratelimit` | The Redis sliding-window rate limiter |
| `shared.audit` | `AuditRecorded`, the event every module publishes for the audit log |
| `shared.logging` | The access log, the user id in every log line, and passing log context to background threads |

Its test jar has the helpers other modules' tests use: `TestPostgres`, `TestRedis` and `MovableClock`.

## messaging

Gets events from the modules to Kafka without losing or inventing any, and keeps what consumers could not handle.

**Tables (schema `messaging`):** `outbox_events` (events waiting to be sent, and sent ones for a while), `job_leases`
(which instance runs a one-at-a-time job), `processed_events` (event ids a consumer group has handled), `dead_letters`
(messages a consumer gave up on).

**Endpoints:** `/api/v1/admin/dead-letters` to list dead letters, read one and send it back to its topic.

**Offers to other modules:** the outbox behind `DomainEventPublisher`, `DirectEventPublisher` for events that skip the
outbox, `EventReader` to read an event from a Kafka record, `ProcessedEvents` to skip duplicates, `ConsumerRetries` for
retry and dead-letter topics, and `JobLease`.

**Jobs:** `OutboxRelay` sends waiting events in order (only on the instance holding the lease), `OutboxBacklog` reports
how many events wait and the age of the oldest, and `OutboxCleanup` deletes sent events and old handled-event records.

## notification

Sends emails and SMS for the other modules, so none of them talks to an email or SMS provider itself.

**Tables (schema `notification`):** `email_outbox`, emails waiting to be sent, with their attempts.

**Offers to other modules:** `EmailOutbox`, which queues an email in the caller's transaction, so it is sent only if the
change it is about was saved; and `SmsService`, which sends an SMS on a background thread after the transaction commits.

**Jobs:** `EmailOutboxSender` sends due emails over SMTP and tries failed ones again later, pausing while the SMTP
server is down; `EmailOutboxBacklog` reports how many wait; `EmailOutboxCleanup` deletes old sent emails.

**Settings:** `EMAIL_SENDER` (`log` or `smtp`) and `SMS_SENDER` (`log` or `twilio`). With `log`, messages only go to the
log, which is what local runs and tests use.

## identity

Who the caller is and what they may do: accounts, the ways to log in, sessions per device, tokens and roles.

**Tables (schema `identity`):** `accounts` and `account_roles`, `sessions` and `refresh_tokens`, `pending_registrations`
(sign-ups waiting for the emailed link), `password_resets`, `otp_codes` (SMS login codes and codes for adding a number),
`role_changes` (who gave or took which role).

**Endpoints:** `/api/v1/auth/*` (register, confirm, login, refresh, logout, password reset, SMS code login),
`/api/v1/accounts/me` (read, delete, add or remove a mobile number), `/api/v1/admin/accounts/*` (find accounts, give and
take roles, delete an account, role history) and the public key set at `/.well-known/jwks.json`.

**Sends:** `AccountRegistered` and `AccountDeleted` on `identity.account-events`; audit records for sign-ups, logins
(failed ones too), logouts, a reused refresh token, password resets, role changes, mobile number changes and deletions.

**Offers to other modules:** `AccountService` (find an account, check a role), `AccountEmailService` (email an account
by id), `RoleListener` and `AccountDeletionListener`.

**Uses:** notification, for the sign-up, password reset and password changed emails and for SMS codes.

**Jobs:** `ExpiredSessionCleanup`, `PendingRegistrationCleanup`, `PasswordResetCleanup` and `OtpCodeCleanup` delete rows
that can no longer be used.

Passwords are hashed with BCrypt. Refresh tokens, links and SMS codes are stored only as hashes. A refresh token works
once; using it again ends the whole session, since an old token coming back usually means someone copied it. The signing
key can be replaced without logging anyone out (see "Rotate the signing key" in local-setup.md). Sign-in endpoints are
rate limited per IP and per email or number.

## store-network

The dark stores and the area each one delivers to.

**Tables (schema `storenetwork`):** `dark_stores` (name, address, location, delivery radius, time zone),
`dark_store_opening_hours`, `store_operators` (which store operator runs which store).

**Endpoints:** `/api/v1/stores/serving` (which store delivers to a location now), `/api/v1/admin/stores/*` (add a store,
read it, manage its operators) and `/api/v1/admin/my-stores`.

**Sends:** audit records for stores added and operators assigned or removed.

**Offers to other modules:** `StoreNetworkService` (find the serving store, read a store), `StoreOperatorService` and
`StoreAccessService` (does this caller run this store).

**Uses:** identity, to check that an account is a store operator, and its `RoleListener` to drop a former operator's
stores.

## catalog

What can be sold: categories two levels deep and the products in them. Prices are the same in every store.

**Tables (schema `catalog`):** `categories`, `products` (with a version that goes up with every change, used by the
search index).

**Endpoints:** `/api/v1/categories`, `/api/v1/categories/{id}/products`, `/api/v1/products/{id}` and
`/api/v1/admin/categories`, `/api/v1/admin/products`.

**Sends:** `ProductChanged` on `catalog.product-events`; audit records for categories and products added.

**Offers to other modules:** `CatalogService` (products by id, pages of products, and Postgres full-text search, which
search falls back to).

## search

Product search on Elasticsearch, kept up to date from catalog and inventory events.

**Data:** no tables. The index `products-v1` behind the alias `products`, one document per product, with the stores
where it is in stock.

**Endpoints:** `/api/v1/products/search`, `/api/v1/products/suggest`, `/api/v1/admin/search/index` and its rebuild.

**Reads:** `catalog.product-events` and `inventory.stock-events` in the consumer group `search-index`.

**Uses:** catalog, inventory and store-network, to rebuild the index from the database and to answer from Postgres when
Elasticsearch is down.

**Jobs:** `SearchIndexBuilder` creates the index when it is missing and rebuilds it next to the old one when asked, then
moves the alias, so searches never see a half-built index.

**Runs on:** the main server, or `search-server` in the three-server layout (`SEARCH_ENABLED=false` on the main server).
`SEARCH_INDEX_ENABLED` turns the index and its consumer on; without it, search always uses Postgres.

## inventory

How many units of each product each store has, and which of them are held for checkouts.

**Tables (schema `inventory`):** `stock` (on hand and reserved per store and product, with a version), `stock_movements`
(every change, with who made it: received, written off, reserved, released, picked), `reservations` and
`reservation_items` (stock held for a checkout).

**Endpoints:** `/api/v1/stores/{storeId}/availability` (public: in stock, few left or out of stock) and
`/api/v1/admin/inventory/*` (receive stock, write off stock, read stock and its movements).

**Sends:** `InStockChanged` on `inventory.stock-events` when a product comes into or runs out of stock at a store; audit
records for stock received and written off.

**Offers to other modules:** `InventoryService` (availability, hold stock for a checkout with all items or none, release
it, take it out of stock when the order is packed).

**Uses:** catalog (the product exists), store-network (the store exists, the caller runs it), identity (who moved the
stock).

**Jobs:** `ReservationExpiry` gives back stock held by checkouts that were never ordered (every 30 seconds), and
`EndedReservationCleanup` deletes ended holds after 7 days.

There are no endpoints to hold stock. Only ordering holds it, as part of a checkout.

## cart

One cart per customer, for one store at a time.

**Tables (schema `cart`):** `carts`, `cart_items` (with the price when added).

**Endpoints:** `/api/v1/cart` and `/api/v1/cart/items/{productId}`.

**Offers to other modules:** `CartService` (read the cart with today's prices and stock, empty it after an order).

**Uses:** catalog (prices, limits, still sold), inventory (stock), store-network (the store exists), and identity's
`AccountDeletionListener` to delete a deleted account's cart.

**Jobs:** `CartCleanup` deletes carts nobody changed for 30 days.

## ordering

Checkouts and orders, from the cart to a delivered or cancelled order.

**Tables (schema `ordering`):** `checkouts` and `checkout_items` (a cart turned into a priced offer with stock held for
10 minutes), `orders` and `order_items`, `order_status_changes` (every move, with who made it).

**Endpoints:** `/api/v1/checkouts`, `/api/v1/orders/*` (place, list, read, cancel, retry the payment) and
`/api/v1/admin/orders/*` (a store's orders, move an order to its next status).

**Sends:** `OrderStatusChanged` on `ordering.order-events` (the whole order after each move); audit records for status
changes.

**Reads:** `ordering.order-events` and `payment.refund-events` in the consumer group `order-emails`, which emails the
customer when the order is confirmed, out for delivery, delivered or cancelled, and when a refund arrives.

**Offers to other modules:** `OrderService` (find an order, rider moves), `OrderProgressService` (what live updates
show), `OrderStatusListener` and `DeliveryEstimator`.

**Uses:** cart, catalog, inventory and store-network at checkout; payment to create, cancel and refund online payments;
identity's `AccountEmailService` for the emails; and `PaymentListener`, through which payment confirms or cancels an
order.

**Jobs:** `CheckoutCleanup` deletes old checkouts; `ConfirmedOrderBacklog` reports orders that stayed CONFIRMED too
long, which an alert watches.

A checkout holds every item or none, and becomes at most one order, so placing it twice gives the same order. An order's
status moves one step at a time, and only the right caller can make each move: the store up to PACKED, the rider after
that, the payment for online orders waiting to be paid.

## payment

Online payments through Razorpay or Stripe, with a simulated gateway for local runs and tests.

**Tables (schema `payment`):** `payments` (one per online order, with its gateway and status), `gateway_events` (webhook
events already applied, so a repeated webhook changes nothing), `refunds`.

**Endpoints:** `/api/v1/payments/webhooks/{razorpay,stripe,simulated}` (checked by the gateway's signature, not a
token), `/api/v1/admin/payments` and `/api/v1/admin/refunds/*`.

**Sends:** `RefundCompleted` on `payment.refund-events`; audit records for refunds, including the ones a platform admin
sent again.

**Offers to other modules:** `PaymentService` (create a payment in the caller's transaction, open it at the gateway,
cancel, refund) and `PaymentListener`.

**Jobs:** `PaymentExpiry` ends payments nobody finished, asking the gateway first in case the webhook was lost;
`GatewayOrderCloser` closes the gateway's side of those payments; `RefundSender` sends refunds and asks about slow ones;
`GatewayEventCleanup` deletes old webhook records.

Gateway calls never happen inside a database transaction. When the configured gateway fails five times in a row, a
circuit breaker sends new payments to the fallback gateway for 30 seconds before trying it again.

## delivery

Riders, their shifts, and getting packed orders to customers.

**Tables (schema `delivery`):** `riders` (store, shift status, last location), `deliveries` (one per packed order, with
its rider and status).

**Endpoints:** `/api/v1/deliveries/estimate` (public), `/api/v1/riders/me/*` (shift, location, current delivery, pick
up, hand over), `/api/v1/orders/{orderId}/delivery` (customer), `/api/v1/admin/stores/{storeId}/riders/*` and
`/api/v1/admin/deliveries`.

**Sends:** `DeliveryStatusChanged` on `delivery.delivery-events`; `RiderLocationRecorded` on `delivery.rider-locations`,
straight to Kafka without the outbox; audit records for riders added and removed.

**Reads:** `delivery.rider-locations` in the consumer group `rider-locations`, to keep each rider's last point.

**Offers to other modules:** `DeliveryTrackingService` (where a delivery and its rider are).

**Uses:** ordering (its `OrderStatusListener` starts a delivery when an order is packed; the rider's moves go through
`OrderService`), store-network, identity (the RIDER role, and its `RoleListener` and `AccountDeletionListener`).
Implements ordering's `DeliveryEstimator`.

**Jobs:** `RiderAssigner` gives each waiting order, oldest first, to the rider of its store who has waited longest
(every 15 seconds, and right away when an order is packed or a rider becomes free).

**Runs on:** the main server. In the three-server layout, rider locations and order tracking run on `tracking-server`
(`TRACKING_ENABLED=false` on the main server); shifts and assignment stay on the main server.

## live-updates

Pushes changes to clients over server-sent events, so apps do not have to poll.

**Data:** no tables. Each server keeps its open streams in memory.

**Endpoints:** `/api/v1/orders/{orderId}/updates` (customer), `/api/v1/riders/me/updates` (rider) and
`/api/v1/admin/orders/updates` (store staff).

**Reads:** `ordering.order-events`, `delivery.delivery-events` and `delivery.rider-locations`, in a consumer group of
its own per server, starting from the newest message.

**Uses:** ordering and delivery for the first snapshot of a stream, store-network to check that the caller runs the
store.

**Runs on:** the main server, or `tracking-server` in the three-server layout.

A stream ends when the access token expires or after 30 minutes. The client connects again with `Last-Event-ID`.

## audit

Keeps a record of who did what to which thing, when and from where, for staff and account actions.

**Tables (schema `audit`):** `records`, split into one partition per month. Rows can only be added; a trigger refuses
updates and deletes.

**Endpoints:** `/api/v1/admin/audit-records`, searched by who, what, target and time, newest first.

**Reads:** `audit.records` in the consumer group `audit-log`.

**Jobs:** `AuditPartitions` creates next months' partitions ahead of time and drops partitions older than the retention
(400 days by default).

Records hold ids, the IP address and the user agent, never names, emails, phone numbers or addresses, so deleting an
account leaves no personal data in the log.

## quick-commerce-server

The main Spring Boot app. It has no business code of its own: it puts every module together, owns the Spring Security
setup, creates the Kafka topics, turns on the scheduler, runs Flyway for every schema, and serves the actuator on a
separate port. Its tests start the whole app against real Postgres, Redis, Kafka, Elasticsearch and Mailpit.

## search-server and tracking-server

Two smaller Spring Boot apps for the three-server layout. Each lists by name the classes it runs from the modules above,
checks access tokens against the main server's key set, and shares the main server's database, Redis, Kafka and
Elasticsearch without migrating anything.
