# API Design

The running server describes itself as an OpenAPI 3.0 document at GET /v3/api-docs, with a Swagger UI at
/swagger-ui.html. Both are served only when API_DOCS_ENABLED=true (local, dev and staging); otherwise those paths
return 404. This file explains the design and the reasons; the generated document is the exact contract and wins if
the two ever differ.

---

## Endpoints, by module

### `identity` — `/api/v1/auth`
| Method | Path                | Auth | Purpose |
|---|---------------------|---|---|
| POST | `/register`         | none | Takes email, password and displayName and emails a link that confirms the email. 202 with no body, the same whether or not the email already has an account. Nothing can log in yet |
| POST | `/register/confirm` | none | Takes the token from the emailed link, creates the account and starts a session. 201 with a token pair. A link works once, for 24 hours, and only the newest link for an email works |
| POST | `/login`            | none | Starts a new session for this device. 200 with a token pair |
| POST | `/refresh`          | none | Rotates the refresh token. Reusing an old one ends the whole session |
| POST | `/logout`           | authenticated | Ends the session of the access token used. 204 |
| POST | `/logout-all`       | authenticated | Ends every session of the caller's account. 204 |
| POST | `/password-reset`         | none | Takes an email and emails a link to set a new password. 202 with no body, the same whether or not the email has an account. Nothing changes until the link is used |
| POST | `/password-reset/confirm` | none | Takes the token from the emailed link and a new password. 204. Every session of the account ends, and an email says the password was changed. A link works once, for 30 minutes, and only the newest link for an account works |

Register, confirming a registration, login, refresh, asking for a password reset and confirming one are rate limited. Over the limit they return 429 `TOO_MANY_ATTEMPTS` with a `Retry-After`
header in seconds. Every allowed attempt counts, successful or not.

| Endpoint                  | Per IP        | Per email         |
|---------------------------|---------------|-------------------|
| `/register`               | 20 per hour   | 5 per hour        |
| `/register/confirm`       | 20 per hour   | -                 |
| `/login`                  | 30 per minute | 10 per 15 minutes |
| `/refresh`                | 60 per minute | -                 |
| `/password-reset`         | 20 per hour   | 5 per hour        |
| `/password-reset/confirm` | 20 per hour   | -                 |

Each limit is a sliding window: the full count can be used at once, and no more than that fits in any one period. A
rejected attempt does not count. IPv6 callers share one limit per /64 network.

An account can be logged in on at most 10 devices at once. Confirming a registration or logging in on an 11th device ends the session that
was used least recently (by its last refresh). That device's access token gets 401 on its next request and its
refresh token gets 401 `INVALID_REFRESH_TOKEN`, so the app shows the login screen. The new login's response does not
change.

### `identity` — public key set
| Method | Path | Auth | Purpose |
|---|---|---|---|
| GET | `/.well-known/jwks.json` | none | The public keys that check access tokens, as a JSON Web Key Set (`application/jwk-set+json`). Cacheable for 15 minutes. Pick the key whose `kid` matches the token's `kid` header |

The set usually holds one key. During a key rotation it holds two: the next key appears at least 15 minutes before it
starts signing, and the previous key stays for 15 minutes 30 seconds after the switch (the access token lifetime plus
30 seconds of clock skew), so every token it signed can still be checked until it expires. A client that caches the
set and meets a `kid` it does not have should fetch the set again. A token with no `kid`, or a `kid` that is not in
the set, gets 401.

### `customer` — `/api/v1/customer`
| Method | Path | Auth | Purpose |
|---|---|---|---|
| PUT | `/profile` | authenticated | Upsert — no separate registration step |
| GET | `/profile` | authenticated | |
| POST | `/addresses` | authenticated | First address added becomes the default automatically |
| DELETE | `/addresses/{id}` | authenticated | |
| POST | `/addresses/{id}/default` | authenticated | |

### `storenetwork`

| Method | Path | Auth | Purpose |
|---|---|---|---|
| POST | `/api/v1/admin/stores` | PLATFORM_ADMIN | Add a dark store. 201 with `Location` and the store |
| GET | `/api/v1/admin/stores/{id}` | PLATFORM_ADMIN | Read one store. 404 STORE_NOT_FOUND |
| GET | `/api/v1/stores/serving?latitude=&longitude=` | none | Which store delivers to a location right now |

A store has a name, address, latitude and longitude, a service radius in metres (100 to 15000), an IANA time zone and
opening hours: one entry per open day with `day`, `opensAt` and `closesAt` in local time. If `closesAt` is not after
`opensAt`, the store closes on the next day, so `00:00` to `00:00` is open all day. A day that is not listed is closed.

`GET /api/v1/stores/serving` always answers 200 with `Cache-Control: no-store`, because "we don't deliver here" is a
normal answer, not an error:

| Outcome | Body |
|---|---|
| A store delivers now | `{"serviceable": true, "storeId", "storeName", "distanceMeters"}` |
| No store covers the location | `{"serviceable": false, "reason": "NOT_SERVICEABLE"}` |
| Covered, but every covering store is closed | `{"serviceable": false, "reason": "STORE_CLOSED", "storeId", "storeName", "opensAt"}` |

The nearest open store serves; on a tie the lower id wins. With STORE_CLOSED, the store named is the one that opens
first. A missing or out-of-range latitude or longitude gets 400 VALIDATION_FAILED.

### `catalog`

| Method | Path | Auth | Purpose |
|---|---|---|---|
| POST | `/api/v1/admin/categories` | CATALOG_ADMIN/PLATFORM_ADMIN | Add a category. 201 with the category |
| POST | `/api/v1/admin/products` | CATALOG_ADMIN/PLATFORM_ADMIN | Add a product. 201 with `Location` and the product |
| GET | `/api/v1/categories` | none | Top-level categories with their subcategories |
| GET | `/api/v1/categories/{id}/products?page=&size=` | none | One page of a category's products. 404 CATEGORY_NOT_FOUND |
| GET | `/api/v1/products/search?q=&page=&size=` | none | One page of matching products, best first |
| GET | `/api/v1/products/{id}` | none | One product. 404 PRODUCT_NOT_FOUND |

Categories go two levels deep. A category without `parentId` is top-level; with one, it is a subcategory of that
top-level category. Names are unique under one parent, ignoring letter case: a repeat gets 409 CATEGORY_NAME_TAKEN.
An unknown parent gets 400 UNKNOWN_PARENT_CATEGORY, and a subcategory as parent gets 400 PARENT_IS_SUBCATEGORY.

A product has a name, an optional brand and description, a pack size such as `500 ml`, a category, an MRP and a
price in rupees with at most two decimals, and `maxPerOrder` from 1 to 50. The price may not be above the MRP
(400 PRICE_ABOVE_MRP), and an unknown category gets 400 UNKNOWN_CATEGORY. Money in answers is
`{"amount": 27.50, "currency": "INR"}`. Prices are the same in every store for now.

Lists sort by name, ignoring letter case. `page` counts from 0 (at most 1000) and `size` is 1 to 50, 20 by default.
The answer is `{"products", "page", "size", "hasMore"}`, with no total. Search matches the start of each word of
`q` in the name or brand, so `amu mil` finds "Amul Taaza Toned Milk"; only letters and digits in `q` count.

Every public catalog answer has `Cache-Control: max-age=60, public`, so a change can take a minute to show.

### `inventory`

| Method | Path | Auth | Purpose |
|---|---|---|---|
| POST | `/api/v1/admin/inventory/receipts` | STORE_OPERATOR/PLATFORM_ADMIN | Record units that arrived at a store. 200 with the new counts |
| POST | `/api/v1/admin/inventory/write-offs` | STORE_OPERATOR/PLATFORM_ADMIN | Take damaged, expired or lost units out of stock. 200 with the new counts |
| GET | `/api/v1/admin/inventory/stock?storeId=&productId=` | STORE_OPERATOR/PLATFORM_ADMIN | On hand, reserved and available units. 404 STOCK_NOT_FOUND |
| GET | `/api/v1/stores/{storeId}/availability?productIds=` | none | IN_STOCK, FEW_LEFT or OUT_OF_STOCK for up to 50 products |

Each store keeps its own count of each product: `onHand` units are on the shelves, `reserved` units are held for
orders not picked yet, and `available` is `onHand - reserved`. A receipt takes 1 to 100000 units for a store and an
active product; an unknown one gets 400 UNKNOWN_STORE or UNKNOWN_PRODUCT. A write-off also needs a `reason` of
`DAMAGED`, `EXPIRED` or `LOST`, and can only take available units: units held for orders get 409 NOT_ENOUGH_STOCK.

The availability answer lists each product in the order asked and never shows counts. FEW_LEFT means 5 or fewer
available (`inventory.few-left-at`). A product the store never had, and an unknown store, are OUT_OF_STOCK. The
answer has `Cache-Control: no-store`, because stock changes with every order. IN_STOCK is not a promise: units are
held only at checkout.

There are no HTTP endpoints to reserve, pick or release stock. Ordering calls the inventory module inside the app,
so no client can hold stock without placing an order. A checkout's reservation holds every item or none, for at most
an hour, and units whose hold ran out are given back within 30 seconds (`inventory.reservation-expiry.interval`).
Once the order is placed, its units stay held until the store packs the order or it is cancelled.

### `cart`

| Method | Path | Auth | Purpose |
|---|---|---|---|
| GET | `/api/v1/cart` | CUSTOMER | The caller's cart. An empty cart with `storeId: null` when there is none |
| PUT | `/api/v1/cart/items/{productId}` | CUSTOMER | Add a product or change its quantity. 200 with the cart |
| DELETE | `/api/v1/cart/items/{productId}` | CUSTOMER | Remove a product. 200 with the cart, also when it was not there |
| DELETE | `/api/v1/cart` | CUSTOMER | Empty the cart. 204 |

Every account has one cart, and every endpoint works on the caller's own: the account comes from the access token,
never from the request. Staff accounts without the CUSTOMER role get 403.

The PUT body is `{"storeId", "quantity"}`. `quantity` is the new total for the product, 1 to 50, so sending the same
request twice is safe. The store must exist and be active (400 UNKNOWN_STORE) and the product must be sold
(400 UNKNOWN_PRODUCT). A quantity above the product's `maxPerOrder` gets 400 ABOVE_MAX_PER_ORDER, and a 51st
different product gets 409 CART_FULL. A store other than the cart's moves the cart there and keeps its items.

The answer is `{"storeId", "items", "total", "pricesChanged", "hasUnavailableItems"}`. Items come in the order they
were first added. Each has `productId`, `name`, `packSize`, `quantity`, `maxPerOrder`, today's `price`, the
`priceWhenAdded` the customer last set it at, `lineTotal` and `availability`: IN_STOCK, FEW_LEFT, OUT_OF_STOCK or
NO_LONGER_SOLD. For NO_LONGER_SOLD, `price`, `lineTotal` and `maxPerOrder` are null and the name is the one it had when
added. `total` adds up the items that can be bought now, at today's prices. `pricesChanged` is true when an item's
price differs from `priceWhenAdded`; setting the item again takes today's price. Availability is a hint: units are held
only at checkout. Answers have `Cache-Control: no-store`.

A cart nobody changed for 30 days is deleted (`cart.cleanup.keep-for`).

### `ordering`

| Method | Path | Auth | Purpose |
|---|---|---|---|
| POST | `/api/v1/checkouts` | CUSTOMER | Check out the caller's cart: holds every item for 10 minutes. 201 with the checkout |
| POST | `/api/v1/orders` | CUSTOMER | Place the order from a checkout. 201 with the order, or 200 with it when the checkout was already ordered |
| GET | `/api/v1/orders?page=&size=` | CUSTOMER | The caller's orders, newest first |
| GET | `/api/v1/orders/{orderId}` | CUSTOMER | One of the caller's orders. 404 ORDER_NOT_FOUND |
| POST | `/api/v1/orders/{orderId}/cancel` | CUSTOMER | Cancel before the store starts picking. 200 with the order |
| GET | `/api/v1/admin/orders?storeId=&status=&page=&size=` | STORE_OPERATOR/PLATFORM_ADMIN | A store's orders with one status, oldest first |
| POST | `/api/v1/admin/orders/{orderId}/status` | STORE_OPERATOR/PLATFORM_ADMIN | Move an order to its next status. 200 with the order |

Checkout and orders always work on the caller's own cart and orders: the account comes from the access token. Another
customer's checkout or order answers 404, as if it did not exist. Staff accounts without the CUSTOMER role get 403.
Every answer has `Cache-Control: no-store`.

The checkout body is `{"address", "latitude", "longitude"}`: the address the rider reads (1 to 300 characters) and the
point the store is chosen for. The store that delivers there must be the cart's store. Checkout takes the whole cart
at today's prices and holds every item in that store until `expiresAt` (`ordering.checkout-hold-for`, 10 minutes).
The answer is `{"id", "storeId", "items", "total", "pricesChanged", "deliveryAddress", "expiresAt"}`; each item has
today's `price` and `priceChanged` when it differs from the cart. A customer has at most one checkout holding items:
a new checkout releases the previous one's items. When a checkout is refused, nothing is held:

| Status | Code | When | Extra fields |
|---|---|---|---|
| 422 | `NOT_SERVICEABLE` | No store delivers to the point | |
| 409 | `STORE_CLOSED` | The store that delivers there is closed now | `opensAt` |
| 409 | `CART_EMPTY` | The cart has no items | |
| 409 | `CART_FOR_ANOTHER_STORE` | The cart is for another store than the one that delivers there. Setting any item with the new store moves the cart | `cartStoreId`, `servingStoreId` |
| 409 | `NO_LONGER_SOLD` | Some products were taken out of the catalog | `productIds` |
| 409 | `ABOVE_MAX_PER_ORDER` | Some quantities are above the product's limit now | `products`: `productId`, `quantity`, `maxPerOrder` |
| 409 | `OUT_OF_STOCK` | The store has too few of some products; every one is listed | `shortages`: `productId`, `requested`, `available` |
| 409 | `CHECKOUT_IN_PROGRESS` | Another checkout of the same customer started at the same moment | |

The place-order body is `{"checkoutId", "paymentMethod"}`; `CASH_ON_DELIVERY` is the only method for now. The order
keeps the checkout's items, prices and address, and the cart is emptied. A checkout becomes at most one order, so a
client whose answer was lost sends the same request again and gets the same order with 200. An unknown checkout gets
404 CHECKOUT_NOT_FOUND. A checkout whose hold ran out gets 409 CHECKOUT_EXPIRED, and one replaced by a newer checkout
gets 409 CHECKOUT_REPLACED; the client checks out again in both cases.

An order is `{"id", "storeId", "status", "items", "total", "paymentMethod", "deliveryAddress", "placedAt",
"history"}`. `history` lists every status with `changedAt`, oldest first. The status moves one step at a time:
CONFIRMED, PICKING, PACKED, OUT_FOR_DELIVERY, DELIVERED. PACKED takes the units out of the store's stock. CANCELLED is
possible while CONFIRMED or PICKING and gives the units back; a customer can cancel only while it is CONFIRMED. Any
other move gets 409 STATUS_CHANGE_NOT_ALLOWED with the order's `status`. Moving an order to the status it already has,
or cancelling a cancelled order, answers 200 and changes nothing. The status body is `{"status"}`.

Order lists are `{"orders", "page", "size", "hasMore"}`, with `page` from 0 and `size` 1 to 50 (20 when left out).
Checkouts are deleted a day after they were made (`ordering.checkout-cleanup.keep-for`); orders are kept.


### `payment`

| Method | Path | Auth | Purpose |
|---|---|---|---|
| POST | `/api/v1/payments/webhooks/razorpay` | Razorpay signature, no token | Razorpay reports a captured payment or a failed attempt. 200 with `{"outcome"}` |
| POST | `/api/v1/payments/webhooks/simulated` | simulated gateway signature, no token | The simulated gateway (local runs and tests) reports the same. 200 with `{"outcome"}` |
| GET | `/api/v1/admin/payments?orderId=` | PLATFORM_ADMIN | An order's online payment. 404 PAYMENT_NOT_FOUND |

An order paid online gets one payment. Ordering starts it in-process (there is no endpoint for it): the payment opens
an order at the gateway for new payments (`PAYMENT_GATEWAY`, RAZORPAY or SIMULATED) and the customer has 10 minutes to
pay (`payment.pay-within`). The payment remembers that gateway; everything later for it (webhooks, the expiry check)
goes to that gateway even if new payments move to another. The status is PENDING, then PAID, EXPIRED or CANCELLED. A
failed attempt, such as a declined card, keeps it PENDING so the customer can try again; `failedAttempts` and
`lastFailureReason` show what happened. If the gateway does not answer in time, the payment is kept without a gateway
order; starting it again first asks the gateway for an order opened under this payment's id, so a call that timed out
after the gateway opened the order never leads to a second one. Every 30 seconds a job looks at payments whose time ran
out and asks their gateway first, so a payment whose webhook was lost still becomes PAID.

Each webhook is for its gateway only and carries no access token; each is turned on only with its gateway.

- **Razorpay:** `X-Razorpay-Signature` is the hex HMAC-SHA256 of the raw body with the webhook secret set in the
  Razorpay dashboard (`RAZORPAY_WEBHOOK_SECRET`), and `X-Razorpay-Event-Id` identifies the event. The body is
  Razorpay's event; `payment.captured` and `payment.failed` are used, read from `payload.payment.entity` (amount in
  paise). A missing or wrong signature gets 401 INVALID_SIGNATURE; a missing event id or a body that is not an event
  gets 400.
- **Simulated:** `X-Webhook-Timestamp` is the Unix time in seconds and `X-Webhook-Signature` is the hex HMAC-SHA256 of
  `timestamp + "." + body` with `PAYMENT_WEBHOOK_SECRET`. A missing or wrong signature, or a timestamp more than 5
  minutes from ours, gets 401 INVALID_SIGNATURE. The body is
  `{"id", "type", "gatewayOrderId", "gatewayPaymentId", "amount", "currency", "failureReason"}`; `type` is
  `payment.captured` (needs `amount` and `currency`) or `payment.failed`.

On both, a body that is not JSON gets 400 MALFORMED_REQUEST and one missing a field it needs gets 400
VALIDATION_FAILED. Everything else answers 200 so the gateway stops sending it, with `outcome`:

| Outcome | When |
|---|---|
| `APPLIED` | The event changed the payment |
| `DUPLICATE` | This gateway sent an event with this id before; nothing changed |
| `IGNORED` | Another event type, a gateway order this gateway does not hold for us, or a capture of another amount than the payment's |

A capture that arrives after the payment expired or was cancelled is kept and shows `paidAfterEnd: true`: that money
has to go back to the customer. A payment is `{"id", "orderId", "accountId", "amount", "status", "gateway",
"gatewayOrderId", "gatewayPaymentId", "failedAttempts", "lastFailureReason", "createdAt", "expiresAt", "paidAt",
"paidAfterEnd"}`, sent with `Cache-Control: no-store`. `gateway` is null only while the payment has no gateway order.

### `fulfilment` — `/api/v1/fulfilment`
| Method | Path | Auth | Purpose |
|---|---|---|---|
| POST | `/riders` | STORE_OPERATOR/PLATFORM_ADMIN | |
| POST | `/riders/{id}/shift/start` | RIDER/PLATFORM_ADMIN | |
| POST | `/riders/{id}/shift/end` | RIDER/PLATFORM_ADMIN | |
| POST | `/riders/{id}/location` | RIDER/PLATFORM_ADMIN | |
| GET | `/riders/{id}` | authenticated | |
| POST | `/assignments` | STORE_OPERATOR/PLATFORM_ADMIN |  |
| POST | `/trips/{id}/pickup` | RIDER/PLATFORM_ADMIN | |
| POST | `/trips/{id}/deliver` | RIDER/PLATFORM_ADMIN | |
| GET | `/trips/{id}` | authenticated | |


### `tracking` — `/api/v1/tracking`
| Method | Path | Auth | Purpose |
|---|---|---|--|
| POST | `/trips/{tripId}/positions` | RIDER/PLATFORM_ADMIN | |
| GET | `/trips/{tripId}` | authenticated | Latest known position |
| GET | `/trips/{tripId}/stream` | authenticated |  |
| POST | `/trips/{tripId}/complete` | RIDER/PLATFORM_ADMIN |  |
| GET | `/trips/{tripId}/route` | authenticated |  |

### `flashsale` — `/api/v1/flashsale`


### `notification` — `/api/v1/notifications`
| Method | Path | Auth | Purpose |
|---|---|---|---|
| POST | `/send` | authenticated | The only demonstrable entry point today — no other module calls `NotificationPort` over HTTP; `ordering` calls it in-process (ADR-0028) |
| GET | `/preferences` | authenticated | Defaults to every channel enabled |
| PUT | `/preferences` | authenticated | |


## Error codes

Every error body is an RFC 9457 problem (`application/problem+json`) with a `code` field that clients can switch on:

    {"type": "about:blank", "title": "Bad Request", "status": 400, "detail": "Some fields are missing or invalid",
     "instance": "/api/v1/auth/register", "code": "VALIDATION_FAILED",
     "errors": [{"field": "email", "message": "must be a well-formed email address"}]}

| Status | Code | When |
|---|---|---|
| 400 | `VALIDATION_FAILED` | A field is missing or has the wrong shape. `errors` lists each field |
| 400 | `MALFORMED_REQUEST` | The body is missing or is not valid JSON |
| 400 | `INVALID_REGISTRATION_LINK` | Confirm with a token that is unknown, already used, replaced by a newer registration, or expired |
| 400 | `WEAK_PASSWORD` | Register or set a new password with a password under 8 characters or over 72 bytes |
| 400 | `INVALID_PASSWORD_RESET_LINK` | Confirm a password reset with a token that is unknown, already used, replaced by a newer link, or expired |
| 401 | `INVALID_CREDENTIALS` | Login with a wrong password or an unknown email (same answer for both) |
| 401 | `INVALID_REFRESH_TOKEN` | Refresh with an unknown, expired, reused or logged-out token |
| 401 | `INVALID_SIGNATURE` | A payment webhook with a missing or wrong signature, or (simulated gateway) a timestamp more than 5 minutes from ours |
| 403 | `ACCOUNT_LOCKED` | Login to a locked account with the right password, or confirm a password reset for a locked account |
| 404 | `PAYMENT_NOT_FOUND` | Look up the payment of an order that has no online payment |
| 409 | `EMAIL_ALREADY_REGISTERED` | Confirm a registration for an email that got an account after the link was sent |
| 429 | `TOO_MANY_ATTEMPTS` | Register, confirm a registration, login, refresh, ask for a password reset or confirm one over a rate limit. Wait for the Retry-After seconds |
| 500 | `INTERNAL_ERROR` | A bug on our side. Details are only in the server log |

A missing or rejected access token gets 401 with an empty body and a `WWW-Authenticate: Bearer` header.
