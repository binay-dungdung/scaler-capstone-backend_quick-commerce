# Requirements

Every requirement here has an ID. IDs are referenced from ADRs, design documents and
test names, giving a traceability chain: **FR/NFR → ADR → design → test**. Maintaining
that chain is cheap from day one and impossible to reconstruct later.

---

## 1. Domain framing

### 1.1 Why this is not generic e-commerce

Quick commerce differs from general e-commerce in three ways that determine the entire
architecture. If a design does not reflect these, it is an e-commerce design wearing a
quick-commerce label.

1. **Inventory is store-scoped, not global.** Stock exists in a specific dark store.
   The question "is this product in stock?" has no globally correct answer — only
   "is this SKU sellable at store X right now?"
2. **The delivery promise is a capacity commitment, not marketing.** Accepting an order
   consumes picker-minutes and rider-minutes. A system that accepts orders it cannot
   fulfil has failed, even if every item was in stock.
3. **Offer validity is a function of location + time + capacity.** Serviceability,
   store operating hours, and current load all gate what a customer may be shown and
   what they may buy.

### 1.2 Subdomain classification

DDD prescribes investing engineering effort in proportion to strategic value, not
evenly across the system. This table is the budget.

| Subdomain | Type |
|---|---|---|
| Inventory & Reservation | **Core** |
| Order Promising & Ordering | **Core** |
| Flash Sale / Admission Control | **Core** |
| Fulfilment (assignment, trips, capacity) | **Core** |
| Store Network & Serviceability | Supporting |
| Catalog | Supporting | Functional, read-optimised |
| Cart | Supporting | Functional |
| Live Tracking | Supporting (technical) |
| Identity & Access | Generic |
| Payments | Generic |
| Notifications | Generic |
| Customer Profile | Generic |


---

## 2. Requirements

### 2.1 Actors

| Actor | Description |
|---|---|
| **Customer** | Browses, carts, checks out, tracks orders |
| **Delivery Partner (Rider)** | Goes on shift, accepts trips, emits GPS, marks delivery |
| **Store Operator / Picker** | Confirms picks, adjusts on-hand, marks damage, receives stock |
| **Catalog Admin** | Manages products, categories, price books |
| **Campaign Manager** | Configures and activates flash sales |
| **Platform Operator (SRE)** | Health, metrics, topology, projection rebuilds |
| **External Systems** | Mock payment service provider; mock SMS/push gateway |

### 2.2 Functional requirements

#### Discovery

| ID | Requirement |
|---|---|
| FR-01 | Resolve a customer delivery location to a serving dark store, or reject it as non-serviceable with a typed reason |
| FR-02 | Browse categories and products **scoped to the resolved store** |
| FR-03 | Search, filter and sort products, with store-scoped availability badges |
| FR-04 | Product detail showing live sellable quantity band and per-order purchase cap |

#### Cart

| ID | Requirement |
|---|---|
| FR-05 | Add, update and remove cart lines; a cart is bound to a `(customer, store)` pair |
| FR-06 | Invalidate or re-scope the cart when the customer's serving store changes |
| FR-07 | Snapshot price at add-time; re-price and warn the customer at checkout if it changed |
| FR-08 | Cheap, non-authoritative availability check on cart read |

#### Checkout & promising

| ID | Requirement |
|---|---|
| FR-09 | Issue a **Promise**: authoritative availability check + capacity check + ETA window |
| FR-10 | Promise carries a TTL; expiry releases all associated reservations |
| FR-11 | Reject checkout with a typed reason: `OUT_OF_STOCK`, `NO_CAPACITY`, `STORE_CLOSED`, `NOT_SERVICEABLE`, `CAP_EXCEEDED` |

#### Ordering

| ID | Requirement |
|---|---|
| FR-12 | Place an order against a valid promise; idempotent on a client-supplied key |
| FR-13 | Order lifecycle `CREATED → CONFIRMED → PICKING → PACKED → OUT_FOR_DELIVERY → DELIVERED`, with `CANCELLED` and `FAILED` as terminal states |
| FR-14 | Cancellation with compensations: release reservations, refund payment, unassign rider |
| FR-15 | Order history with pagination, filtering and sorting |

#### Inventory

| ID | Requirement |
|---|---|
| FR-16 | Per-store, per-SKU ledger tracking on-hand, reserved and damaged quantities |
| FR-17 | Operations `reserve`, `confirm` (pick), `release`, `adjust` — all recorded as ledger entries, never as in-place mutation |
| FR-18 | Background sweeper expiring stale reservations |
| FR-19 | Stock-in / replenishment recorded by a store operator |

#### Payments

| ID | Requirement |
|---|---|
| FR-20 | Create a payment intent; simulate authorise, capture, fail and timeout |
| FR-21 | Deterministic, seeded fault injection: configurable failure rate, latency distribution, duplicate callbacks |
| FR-22 | Refund on cancellation, idempotent |

#### Fulfilment

| ID | Requirement |
|---|---|
| FR-23 | Rider registration and shift / availability state machine |
| FR-24 | Assignment of orders to riders via a **pluggable strategy** (nearest-idle, round-robin, batching) |
| FR-25 | Trip lifecycle, including multi-order batching within a trip |
| FR-26 | Store capacity model (picker-minutes, rider slots) consumed by promising (FR-09) |

#### Live tracking

| ID | Requirement |
|---|---|
| FR-27 | Ingest rider GPS at 3–10 second intervals |
| FR-28 | Customer streams live position and ETA for an active order |
| FR-29 | Recompute ETA on a schedule; emit only on material change |
| FR-30 | Persist a compacted route history on trip completion |

#### Flash sale

| ID | Requirement |
|---|---|
| FR-31 | Campaign definition: SKU, participating store set, quantity cap, time window, per-customer cap |
| FR-32 | Admission control that holds under burst load |
| FR-33 | Allocation with TTL, converting to a normal inventory reservation at checkout |
| FR-34 | **Zero oversell**, structurally guaranteed and demonstrably tested |
| FR-35 | Waiting room with queue position feedback when the gate is saturated |

#### Identity & access

| ID | Requirement |
|---|---|
| FR-36 | Registration, login, JWT access tokens, rotating refresh tokens |
| FR-37 | RBAC across `CUSTOMER`, `RIDER`, `STORE_OPERATOR`, `CATALOG_ADMIN`, `CAMPAIGN_MANAGER`, `PLATFORM_ADMIN` |
| FR-38 | Token revocation, logout, logout-all-devices, refresh-token reuse detection |

#### Notifications

| ID | Requirement |
|---|---|
| FR-39 | Event-driven notifications with per-channel adapters and per-customer preference filtering |

#### Platform

| ID | Requirement |
|---|---|
| FR-40 | Health (liveness / readiness / startup), Prometheus metrics, OpenAPI docs, correlation ID propagation |
| FR-41 | Immutable audit trail for all privileged operations |

### 2.3 Non-functional requirements

Vague NFRs are unverifiable and therefore worthless. Each target below is measurable on
a demo-scale cluster and each has a stated verification method.

| ID | Requirement | Target |
|---|---|---|----------------------------------------------------------------------------------|
| NFR-01 | Catalog read latency | p99 ≤ 80 ms |
| NFR-02 | Promise (checkout) latency | p99 ≤ 250 ms |
| NFR-03 | Flash sale admission throughput | ≥ 5,000 req/s sustained over a 60 s burst |
| NFR-04 | Oversell | **Exactly zero**, under any interleaving |
| NFR-05 | GPS ingest throughput | ≥ 2,000 updates/s |
| NFR-06 | Concurrent SSE streams per instance | ≥ 10,000 |
| NFR-07 | Event delivery | At-least-once; all consumers idempotent |
| NFR-08 | Order state consistency | No lost updates; state transitions monotonic |
| NFR-09 | Availability (design target) | 99.9% read paths, 99.5% write paths |
| NFR-10 | RTO / RPO | 15 min / 5 min |
| NFR-11 | Traceability | Every cross-module request carries a trace ID visible end-to-end in Jaeger |
| NFR-12 | Test rigour | ≥ 80% line coverage on `-core` modules; 100% of named domain invariants covered by a named test |
| NFR-13 | Build feedback loop | Single-module change → compile + unit tests in ≤ 30 s |

### 2.4 Out of scope

Scoping discipline is part of the deliverable. These are excluded deliberately, not
overlooked.

- PCI-DSS compliance and handling of real customer card data — a real gateway is planned
  for the demo, but only in **sandbox/test mode** with test credentials, so no real card
  data is ever handled and full PCI-DSS scope stays excluded (see §1.2's Payments row)
- Real mapping / routing provider — replaced by a deterministic haversine + speed-profile
  simulator behind a port, so a real provider is a drop-in adapter
- Multi-tenancy, multi-currency, multi-region, i18n
- Recommendations, personalisation, ML ranking
- Returns, refunds beyond cancellation, subscriptions, loyalty, coupons
- Full customer/rider frontend applications. **Two minimal HTML/JS harnesses are in
  scope** — flash sale and live tracking — because those features are invisible in a
  REST client and therefore invisible in a demo.
- A real rider mobile application. A **rider simulator service** is in scope and drives
  the entire demo.
- Cloud-provider-specific infrastructure; deployment targets local Kubernetes (kind/minikube)

---

## 3. Traceability

Each requirement is expected to appear in at least one downstream artefact:

```
FR-34 (zero oversell)
  └─ ADR-006 (flash sale: atomic Lua over distributed locking)
      └─ LLD §Flash Sale (admission pipeline)
          └─ FlashSaleInvariantTest.allocationsNeverExceedCampaignCap()
          └─ FlashSaleChaosTest.redisFailureDoesNotOversell()
              └─ Evaluation §5.3 (measured result)
```

A requirement with no downstream artefact is either unimplemented or unnecessary. This
is audited at the end of each phase.
