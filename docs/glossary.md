# Glossary — Ubiquitous Language

This is a binding document. Every term below has exactly one meaning across code,
database schema, API contracts, events, commit messages and documentation. Synonyms are
banned. If a new concept appears that is not in this list, it is added here **before**
it appears in code.

Rationale: the most common cause of muddled bounded contexts is two teams (or one
person on two different days) using the same word for two things. Fixing the language
first is cheaper than refactoring later.

---

## Core terms

| Term | Definition | Must not be confused with |
|---|---|---|
| **Dark Store** | A non-retail fulfilment node holding physical stock, staffed by pickers, serving a bounded geographic area. The unit of inventory ownership. | *Warehouse* — regional, supplies dark stores, does not serve customers directly. Out of scope. |
| **Service Area** | The geographic region a dark store is permitted to deliver to, expressed as a polygon (or radius). | *Delivery route* — the actual path a rider takes. |
| **Serviceability** | Whether a given delivery location falls inside an active store's service area at a given time. A property of **location + time**. | *Availability* — a property of **SKU + store**. |
| **Availability** | Whether a specific SKU has uncommitted sellable quantity at a specific dark store. | *Serviceability*. Also not "in the catalog" — a product can exist and be unavailable. |
| **On-hand** | Units physically counted as present in a store. | *Sellable*. |
| **Reserved** | Units committed to an in-flight promise or order but not yet picked. | *Sold*. Reserved units may be released. |
| **Damaged** | Units physically present but not sellable. | *On-hand* (damaged is a subset of on-hand). |
| **Sellable** | `on_hand − reserved − damaged`. The only quantity a customer may be offered. | *On-hand*. Never expose on-hand to customers. |
| **Stock Ledger** | The append-only record of every quantity movement for a (store, SKU). The source of truth. | *Stock level* — a derived projection of the ledger. |
| **Reservation** | A time-bounded claim on sellable quantity, created during promising, consumed at pick, released on expiry or cancellation. | *Allocation* (flash sale). |
| **Promise** | A time-bounded commitment issued at checkout, binding together: a store, a set of reservations, a capacity slot, and an ETA window. Has a TTL. | *Estimate* — non-binding. *Order* — a promise precedes the order. |
| **Capacity Slot** | A unit of fulfilment capability (picker-minutes and rider-minutes) consumed by accepting an order. | *Inventory* — you can have stock and no capacity. |
| **Allocation** | A flash-sale entitlement granting the right to purchase N units of a campaign SKU within T seconds. Converts to a Reservation at checkout. | *Reservation* — an allocation is a pre-authorisation, not yet a claim on inventory. |
| **Admission Gate** | The atomic decision point that grants or refuses a flash-sale allocation. | *Rate limiter* — the limiter protects the system; the gate protects the campaign cap. |
| **Waiting Room** | A queue holding customers when the admission gate is saturated, returning a position token. | *Cart*. |
| **Trip** | A rider's journey from store to one or more delivery points and back to an available state. | *Order*. |
| **Fix** | A single order's leg within a trip (one pickup-to-dropoff segment). | *Trip* — a trip may contain several fixes. |
| **Assignment** | The binding of a trip (or fix) to a specific rider. | *Trip*. |
| **Live Track** | The current position + ETA state for an active order, held in Redis. Ephemeral. | *Route History* — the durable, compacted record written on completion. |
| **Route History** | The compacted, persisted path of a completed trip. | *Live Track*. |
| **Payment Intent** | The record of an attempt to collect money, with its own lifecycle independent of the order. | *Payment* / *Transaction* — a transaction is one attempt against an intent. |

---

## Banned words

| Banned | Use instead | Why |
|---|---|---|
| **Stock** (bare) | `on_hand`, `reserved`, `sellable` | Ambiguous between three different quantities; the ambiguity causes real bugs. |
| **Available** (for locations) | `serviceable` | Collides with SKU availability. |
| **Inventory** (for a single number) | `stock ledger` or a named quantity | Inventory is a bounded context, not a column. |
| **User** | `Account` (identity), `Customer` (profile), `Rider`, `Operator` | "User" hides which context you are in. `identity` owns Accounts; `customer` owns Customers; they are different aggregates with different lifecycles. |
| **Cancel** (unqualified) | `cancelOrder`, `releaseReservation`, `voidPayment`, `abortTrip` | Each context cancels a different thing with different compensations. |
| **Status** | The specific state field name (`orderState`, `paymentState`, `tripState`) | A generic `status` column invites a generic state machine, which invites cross-context coupling. |

---

## Naming conventions derived from this glossary

- **Aggregates** are singular nouns from this list: `Order`, `StoreStock`, `Trip`, `Campaign`.
- **Events** are past-tense facts naming the aggregate: `OrderConfirmed`, `StockReserved`, `AllocationGranted`, `TripStarted`.
- **Commands** are imperative and name the intent: `ReserveStock`, `IssuePromise`, `AssignTrip`.
- **Outcome types** are `<Verb>Outcome` sealed interfaces: `ReservationOutcome`, `AdmissionOutcome`.
- **Typed identifiers** are used across module boundaries: `ProductId`, `StoreId`, `OrderId` — never bare `UUID` or `Long` in a cross-module contract. This makes an argument-order mistake a compile error.

---

## Context-local meanings (deliberate)

Some words legitimately mean different things in different bounded contexts. This is
correct DDD, and the translation happens in the anti-corruption layer, not in the domain.

| Word | In `catalog` | In `ordering` | In `inventory` |
|---|---|---|---|
| **Product** | A merchandisable item with name, media, category, price book entry | A snapshot: name + price + image captured at order time, immutable thereafter | Does not exist; only a `SkuId` and quantities |
| **Price** | Current list price, subject to change | The price the customer agreed to, frozen | Not a concept |

The key consequence: **`ordering` never asks `catalog` "what is this product called?" for a
historical order** — it captured that at order time. An order line is a historical
record, not a live pointer.
