# Low-Level Design


---

## 1. `ordering` — `Order`, `Promise`

### State machines

```mermaid
stateDiagram-v2
    [*] --> ACTIVE: create()
    ACTIVE --> CONSUMED: consume()
    ACTIVE --> EXPIRED: expire()
```

```mermaid
stateDiagram-v2
    [*] --> CREATED: create() (transient — never persisted, see Order's Javadoc)
    CREATED --> CONFIRMED: confirm(paymentRef)
    CREATED --> FAILED: fail()
    CONFIRMED --> CANCELLED: cancel()
    CREATED --> CANCELLED: cancel()
    CONFIRMED --> PICKING: startPicking()
    PICKING --> PACKED: pack()
    PACKED --> OUT_FOR_DELIVERY: dispatch()
    OUT_FOR_DELIVERY --> DELIVERED: deliver()
```


---

## 2. `payment` — `PaymentIntent`


### State machine
```mermaid
stateDiagram-v2
    [*] --> PENDING: pending()
    PENDING --> AUTHORIZED: authorize(gatewayTxnId)
    PENDING --> DECLINED: decline(reason)
    PENDING --> TIMED_OUT: markTimedOut()
    AUTHORIZED --> CAPTURED: capture()
    AUTHORIZED --> REFUNDED: refund()
    CAPTURED --> REFUNDED: refund()
```

### Invariants
1. **`authorize`/`decline`/`markTimedOut` only ever fire from `PENDING`** 
2. **`DECLINED` and `TIMED_OUT` are distinct, not synonyms**
3. **`refund` is allowed from either `AUTHORIZED` or `CAPTURED`**


---

## 3. `fulfilment` — `Rider`, `Shift`, `Trip`, `Assignment`


### Aggregate design

### State machines

```mermaid
stateDiagram-v2
    [*] --> OFFLINE: register()
    OFFLINE --> AVAILABLE: goOnShift(storeId, location)
    AVAILABLE --> OFFLINE: goOffShift()
    AVAILABLE --> ON_TRIP: startTrip()
    ON_TRIP --> AVAILABLE: finishTrip()
```

```mermaid
stateDiagram-v2
    [*] --> ASSIGNED: create()
    ASSIGNED --> PICKED_UP: markPickedUp()
    PICKED_UP --> DELIVERED: markDelivered()
    ASSIGNED --> CANCELLED: cancel()
    PICKED_UP --> CANCELLED: cancel()
```

### Invariants
1. **A rider cannot clock off `ON_TRIP`.** `goOffShift` requires `AVAILABLE`.
2. **An `OFFLINE` rider cannot update location** — nothing should be pinging
   for a rider not on shift.
3. **A trip only accepts another order while `ASSIGNED`** (`isOpenForBatching`)
   — once `PICKED_UP` the rider has physically left the store
4. **A rider carries at most one open trip at a time**


---

## 4. `flashsale` — `Campaign`, `Allocation`

### State machines

```mermaid
stateDiagram-v2
    [*] --> DRAFT: create()
    DRAFT --> ACTIVE: activate()
```

```mermaid
stateDiagram-v2
    [*] --> ACTIVE: grant()
    ACTIVE --> CONSUMED: consume(reservationRef)
    ACTIVE --> [*]: expire (time-based, no explicit transition method)
```

---

## 5. `inventory` — `StoreStock`, `Reservation`

`modules/inventory/inventory-core/src/main/java/.../domain/{StoreStock,Reservation,StockLedgerEntry}.java`

### State machine (`Reservation`)
```mermaid
stateDiagram-v2
    [*] --> ACTIVE: create()
    ACTIVE --> CONFIRMED: confirm()
    ACTIVE --> RELEASED: release()
    ACTIVE --> EXPIRED: expire()
```


---

## 6. `tracking` — `LiveTrack`, `RouteHistory`


