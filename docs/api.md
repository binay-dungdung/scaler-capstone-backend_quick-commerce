# API

Every endpoint of the Quick Commerce backend, grouped by module, with who may call it and the error codes it can
answer with. Request and response bodies are in the OpenAPI document the server builds from the code: GET
`/v3/api-docs`, with Swagger UI at `/swagger-ui.html`. Both are served only when `API_DOCS_ENABLED=true` (local,
Docker and staging); otherwise those paths answer 404. If this file and the OpenAPI document ever differ, the OpenAPI
document is right. The Postman collection in `postman/` has an example request for every endpoint.

## Conventions

All paths start with `/api/v1`, apart from the public key set and the actuator. Bodies are JSON.

### Access tokens

Send `Authorization: Bearer <access token>`. A missing, expired or logged-out token gets 401 with an
empty body and a `WWW-Authenticate: Bearer` header. A token without the role an endpoint needs gets 403. Roles go
into the token at login and at refresh, so a role given or taken shows from the next refresh.

### Who column

`public` needs no token. `signed in` takes any valid token. `customer`, `rider` and `platform admin`
need the CUSTOMER, RIDER or PLATFORM_ADMIN role. `store staff` is STORE_OPERATOR or PLATFORM_ADMIN; a store operator
only sees and changes the stores they were assigned to run, and gets 403 `STORE_NOT_RUN_BY_CALLER` or 404 for
another store. `catalog admin` is CATALOG_ADMIN or PLATFORM_ADMIN.

### Errors

Every error body is an RFC 9457 problem (`application/problem+json`) with a `code` that clients can match
on:

    {"type": "about:blank", "title": "Bad Request", "status": 400, "detail": "Some fields are missing or invalid",
     "instance": "/api/v1/auth/register", "code": "VALIDATION_FAILED",
     "errors": [{"field": "email", "message": "must be a well-formed email address"}]}

Any endpoint that takes a body or parameters can answer 400 `VALIDATION_FAILED` (a field missing or the wrong shape;
`errors` lists each one) or 400 `MALFORMED_REQUEST` (the body is missing or not JSON), so the tables below leave them
out. 500 `INTERNAL_ERROR` is a bug on our side; the details are only in the server log.

### Pages

Lists take `page` (from 0) and `size` (1 to 50, 20 when left out) and answer with the items, `page`, `size`
and `hasMore`. There is no total count. The audit log pages with a cursor instead.

### Caching

Answers that change with every order (cart, checkout, orders, stock, payments) have
`Cache-Control: no-store`. The public catalog answers can be cached for 60 seconds, so a change can take a minute to
show.

### Repeating a request

Setting a cart item, placing an order from a checkout, moving an order to the status it
already has, cancelling a cancelled order and starting or ending a shift twice all answer as the first call did and
change nothing more, so a client whose answer was lost can send the request again.

## identity

| Method | Path | Who | What it does | Errors |
|---|---|---|---|---|
| POST | `/api/v1/auth/register` | public | Takes email, password and displayName and emails a link that confirms the email. 202 with no body, the same whether or not the email already has an account | `WEAK_PASSWORD`, `TOO_MANY_ATTEMPTS` |
| POST | `/api/v1/auth/register/confirm` | public | Takes the token from the link, creates the account and logs it in. 201 with a token pair | `INVALID_REGISTRATION_LINK`, `EMAIL_ALREADY_REGISTERED`, `TOO_MANY_ATTEMPTS` |
| POST | `/api/v1/auth/login` | public | Logs in with email and password and starts a session for this device. 200 with a token pair | `INVALID_CREDENTIALS`, `ACCOUNT_LOCKED`, `TOO_MANY_ATTEMPTS` |
| POST | `/api/v1/auth/refresh` | public | Swaps a refresh token for a new pair. Each refresh token works once; using an old one again ends the session | `INVALID_REFRESH_TOKEN`, `TOO_MANY_ATTEMPTS` |
| POST | `/api/v1/auth/logout` | signed in | Ends the session of the token used. 204 | |
| POST | `/api/v1/auth/logout-all` | signed in | Ends every session of the account. 204 | |
| POST | `/api/v1/auth/password-reset` | public | Emails a link to set a new password. 202 with no body, the same whether or not the email has an account | `TOO_MANY_ATTEMPTS` |
| POST | `/api/v1/auth/password-reset/confirm` | public | Sets the new password with the token from the link, ends every session and emails that the password changed. 204 | `INVALID_PASSWORD_RESET_LINK`, `WEAK_PASSWORD`, `ACCOUNT_LOCKED`, `TOO_MANY_ATTEMPTS` |
| POST | `/api/v1/auth/otp` | public | Sends a login code by SMS to a mobile number (countries set in the config, India by default). 202, the same whether or not the number has an account | `COUNTRY_NOT_SUPPORTED`, `TOO_MANY_ATTEMPTS` |
| POST | `/api/v1/auth/otp/login` | public | Logs in with the code (200), or signs up when the number has no account yet (201, needs displayName) | `INVALID_CODE`, `DISPLAY_NAME_REQUIRED`, `ACCOUNT_LOCKED`, `TOO_MANY_ATTEMPTS` |
| GET | `/api/v1/accounts/me` | signed in | The account, read from the database, so role changes show before the next refresh | `ACCOUNT_NOT_FOUND` |
| DELETE | `/api/v1/accounts/me` | signed in | Deletes the account: removes email, number, name and the addresses of past orders, ends every session, takes away staff roles. Needs a login in the last 10 minutes. 204 | `RECENT_LOGIN_REQUIRED`, `ACCOUNT_HAS_OPEN_ORDERS`, `RIDER_ON_DELIVERY`, `CANNOT_DELETE_PLATFORM_ADMIN` |
| POST | `/api/v1/accounts/me/mobile-number/code` | signed in | Sends a code to a mobile number the account wants to add. 202 | `COUNTRY_NOT_SUPPORTED`, `TOO_MANY_ATTEMPTS` |
| PUT | `/api/v1/accounts/me/mobile-number` | signed in | Adds the number with the code. 200 with the account | `INVALID_CODE`, `MOBILE_NUMBER_HAS_ITS_OWN_ACCOUNT`, `TOO_MANY_ATTEMPTS` |
| DELETE | `/api/v1/accounts/me/mobile-number` | signed in | Removes the number; code login stops working for the account. 204 | `MOBILE_NUMBER_NEEDED_TO_LOG_IN` |
| GET | `/api/v1/admin/accounts?email=` | platform admin | Finds an account by email | `ACCOUNT_NOT_FOUND` |
| GET | `/api/v1/admin/accounts/{accountId}` | platform admin | One account | `ACCOUNT_NOT_FOUND` |
| PUT | `/api/v1/admin/accounts/{accountId}/roles/{role}` | platform admin | Gives a role. 200 with the account | `ACCOUNT_NOT_FOUND` |
| DELETE | `/api/v1/admin/accounts/{accountId}/roles/{role}` | platform admin | Takes a role and ends every session of the account. 200 with the account | `ACCOUNT_NOT_FOUND`, `CANNOT_REVOKE_OWN_ADMIN_ROLE` |
| DELETE | `/api/v1/admin/accounts/{accountId}` | platform admin | Deletes another account, as above. 200 with what is left of it | `ACCOUNT_NOT_FOUND`, `ACCOUNT_HAS_OPEN_ORDERS`, `RIDER_ON_DELIVERY`, `CANNOT_DELETE_PLATFORM_ADMIN` |
| GET | `/api/v1/admin/accounts/{accountId}/role-changes` | platform admin | Roles given to and taken from the account, newest first | |
| GET | `/.well-known/jwks.json` | public | The public keys that check access tokens (`application/jwk-set+json`), cacheable for 15 minutes | |

The roles are CUSTOMER, STORE_OPERATOR, RIDER, CATALOG_ADMIN and PLATFORM_ADMIN. Every new account is a CUSTOMER. The
first platform admin is given the role in the database; after that, platform admins give roles through the API.

An account can be logged in on at most 10 devices at once. Logging in on an 11th ends the session used least
recently, whose next request gets 401 and whose refresh token gets 401 `INVALID_REFRESH_TOKEN`.

The sign-in endpoints are rate limited. Over a limit they answer 429 `TOO_MANY_ATTEMPTS` with a `Retry-After` header
in seconds. Every allowed attempt counts, successful or not; a refused one does not. Each limit is a sliding window,
and IPv6 callers share one limit per /64 network.

| Endpoint | Per IP | Per email or number |
|---|---|---|
| `/register` | 20 per hour | 5 per hour |
| `/register/confirm` | 20 per hour | |
| `/login` | 30 per minute | 10 per 15 minutes |
| `/refresh` | 60 per minute | |
| `/password-reset` | 20 per hour | 5 per hour |
| `/password-reset/confirm` | 20 per hour | |
| `/otp` and `/mobile-number/code` | 20 per hour | 5 per hour |
| `/otp/login` and `PUT /mobile-number` | 30 per 15 minutes | 10 per 15 minutes |

The key set usually holds one key. During a key rotation it holds two: the next key appears at least 15 minutes before
it starts signing, and the previous key stays for 15 minutes 30 seconds after the switch (the access token lifetime
plus 30 seconds of clock skew). A client that caches the set and meets a `kid` it does not have should fetch the set
again.

## store-network

| Method | Path | Who | What it does | Errors |
|---|---|---|---|---|
| GET | `/api/v1/stores/serving?latitude=&longitude=` | public | Which store delivers to a location now | |
| POST | `/api/v1/admin/stores` | platform admin | Adds a dark store. 201 with `Location` | |
| GET | `/api/v1/admin/stores/{id}` | platform admin | One store | `STORE_NOT_FOUND` |
| GET | `/api/v1/admin/stores/{id}/operators` | platform admin | The store operators who run the store | `STORE_NOT_FOUND` |
| PUT | `/api/v1/admin/stores/{id}/operators/{accountId}` | platform admin | Lets a store operator run the store | `STORE_NOT_FOUND`, `NOT_A_STORE_OPERATOR` |
| DELETE | `/api/v1/admin/stores/{id}/operators/{accountId}` | platform admin | Stops them running it. 204 | |
| GET | `/api/v1/admin/my-stores` | store staff | The stores the caller runs | |

A store has a name, address, latitude and longitude, a service radius in metres (100 to 15000), an IANA time zone and
opening hours: one entry per open day with `day`, `opensAt` and `closesAt` in local time. If `closesAt` is not after
`opensAt`, the store closes on the next day, so `00:00` to `00:00` is open all day. A day that is not listed is closed.

`/stores/serving` always answers 200, because "we don't deliver here" is a normal answer:

| Outcome | Body |
|---|---|
| A store delivers now | `{"serviceable": true, "storeId", "storeName", "distanceMeters"}` |
| No store covers the location | `{"serviceable": false, "reason": "NOT_SERVICEABLE"}` |
| Covered, but every covering store is closed | `{"serviceable": false, "reason": "STORE_CLOSED", "storeId", "storeName", "opensAt"}` |

The nearest open store serves; on a tie the lower id wins.

## catalog

| Method | Path | Who | What it does | Errors |
|---|---|---|---|---|
| GET | `/api/v1/categories` | public | Top-level categories with their subcategories, by name | |
| GET | `/api/v1/categories/{id}/products?page=&size=` | public | One page of a category's products | `CATEGORY_NOT_FOUND` |
| GET | `/api/v1/products/{id}` | public | One product | `PRODUCT_NOT_FOUND` |
| POST | `/api/v1/admin/categories` | catalog admin | Adds a category, or a subcategory with `parentId` | `CATEGORY_NAME_TAKEN`, `UNKNOWN_PARENT_CATEGORY`, `PARENT_IS_SUBCATEGORY` |
| POST | `/api/v1/admin/products` | catalog admin | Adds a product. 201 with `Location` | `UNKNOWN_CATEGORY`, `PRICE_ABOVE_MRP` |

Categories go two levels deep, and names are unique under one parent, ignoring letter case. A product has a name, an
optional brand and description, a pack size such as `500 ml`, a category, an MRP and a price in rupees with at most
two decimals (the price may not be above the MRP), and `maxPerOrder` from 1 to 50. Money is
`{"amount": 27.50, "currency": "INR"}`. Prices are the same in every store.

## search

| Method | Path | Who | What it does | Errors |
|---|---|---|---|---|
| GET | `/api/v1/products/search?q=&storeId=&page=&size=` | public | Products matching every word of `q`, best first | |
| GET | `/api/v1/products/suggest?q=&storeId=&size=` | public | A few products for a search box, while the customer types | |
| GET | `/api/v1/admin/search/index` | platform admin | The search index's state | |
| POST | `/api/v1/admin/search/index/rebuild` | platform admin | Rebuilds the index from the database next to the old one, then switches. 202 | `REBUILD_RUNNING`, `SEARCH_INDEX_OFF` |

Search runs on Elasticsearch. It forgives a typo in a longer word, knows words that mean the same ("dahi" finds curd)
and matches word starts ("amu mil"). With `storeId`, products in stock at that store come first and each says
whether it is in stock there. When Elasticsearch is down, Postgres full-text search answers instead: then only word
starts match and stock does not change the order. These endpoints run on `search-server` when the backend is split.

## inventory

| Method | Path | Who | What it does | Errors |
|---|---|---|---|---|
| GET | `/api/v1/stores/{storeId}/availability?productIds=` | public | IN_STOCK, FEW_LEFT or OUT_OF_STOCK for up to 50 products | |
| POST | `/api/v1/admin/inventory/receipts` | store staff | Records units that arrived at a store (1 to 100000). 200 with the new counts | `UNKNOWN_STORE`, `UNKNOWN_PRODUCT` |
| POST | `/api/v1/admin/inventory/write-offs` | store staff | Takes DAMAGED, EXPIRED or LOST units out of stock. 200 with the new counts | `NOT_ENOUGH_STOCK` |
| GET | `/api/v1/admin/inventory/stock?storeId=&productId=` | store staff | On hand, reserved and available units | `STOCK_NOT_FOUND` |
| GET | `/api/v1/admin/inventory/movements?storeId=&productId=&page=&size=` | store staff | Every change to that stock, newest first, with who made it | |

Each store keeps its own count of each product: `onHand` units are on the shelves, `reserved` units are held for
orders not packed yet, and `available` is `onHand - reserved`. A write-off can only take available units.

The availability answer never shows counts. FEW_LEFT means 5 or fewer available. A product the store never had is
OUT_OF_STOCK. IN_STOCK is not a promise: units are held only at checkout.

There are no endpoints to reserve or release stock. Ordering calls inventory inside the app, so no client can hold
stock without checking out. A checkout holds every item or none.

## cart

| Method | Path | Who | What it does | Errors |
|---|---|---|---|---|
| GET | `/api/v1/cart` | customer | The caller's cart; empty with `storeId: null` when there is none | |
| PUT | `/api/v1/cart/items/{productId}` | customer | Sets a product's quantity, 1 to 50. 200 with the cart | `UNKNOWN_STORE`, `UNKNOWN_PRODUCT`, `ABOVE_MAX_PER_ORDER`, `CART_FULL` |
| DELETE | `/api/v1/cart/items/{productId}` | customer | Removes a product. 200 with the cart, also when it was not there | |
| DELETE | `/api/v1/cart` | customer | Empties the cart. 204 | |

Every account has one cart, and the account comes from the access token. The PUT body is `{"storeId", "quantity"}`,
where `quantity` is the new total. A store other than the cart's moves the cart there and keeps its items.

Each item shows today's `price`, the `priceWhenAdded`, `lineTotal` and `availability`: IN_STOCK, FEW_LEFT,
OUT_OF_STOCK or NO_LONGER_SOLD. `total` adds up the items that can be bought now, at today's prices, and
`pricesChanged` is true when any price differs from when it was added. A cart nobody changed for 30 days is deleted.

## ordering

| Method | Path | Who | What it does | Errors |
|---|---|---|---|---|
| POST | `/api/v1/checkouts` | customer | Checks out the cart for an address and point, holding every item for 10 minutes. 201 | see below |
| POST | `/api/v1/orders` | customer | Places the order from a checkout with `CASH_ON_DELIVERY` or `ONLINE`. 201, or 200 when that checkout was already ordered | `CHECKOUT_NOT_FOUND`, `CHECKOUT_EXPIRED`, `CHECKOUT_REPLACED` |
| GET | `/api/v1/orders?page=&size=` | customer | The caller's orders, newest first | |
| GET | `/api/v1/orders/{orderId}` | customer | One of the caller's orders | `ORDER_NOT_FOUND` |
| POST | `/api/v1/orders/{orderId}/cancel` | customer | Cancels while the order is CONFIRMED | `ORDER_NOT_FOUND`, `STATUS_CHANGE_NOT_ALLOWED` |
| POST | `/api/v1/orders/{orderId}/payment` | customer | Opens an online order's payment at the gateway again, when the first try could not reach one | `ORDER_NOT_FOUND`, `ORDER_NOT_AWAITING_PAYMENT`, `PAYMENT_TIME_RAN_OUT`, `PAYMENT_GATEWAY_UNAVAILABLE` (503) |
| GET | `/api/v1/admin/orders?storeId=&status=&page=&size=` | store staff | A store's orders with one status, oldest first | |
| POST | `/api/v1/admin/orders/{orderId}/status` | store staff | Moves an order to its next status, or cancels it | `ORDER_NOT_FOUND`, `STATUS_CHANGE_NOT_ALLOWED` |

Another customer's checkout or order answers 404, as if it did not exist.

A refused checkout holds nothing:

| Status | Code | When | Extra fields |
|---|---|---|---|
| 422 | `NOT_SERVICEABLE` | No store delivers to the point | |
| 409 | `STORE_CLOSED` | The store that delivers there is closed now | `opensAt` |
| 409 | `STORE_BUSY` | The store has more orders than its riders can deliver soon; `Retry-After` header | |
| 409 | `CART_EMPTY` | The cart has no items | |
| 409 | `CART_FOR_ANOTHER_STORE` | The cart is for another store than the one that delivers there | `cartStoreId`, `servingStoreId` |
| 409 | `NO_LONGER_SOLD` | Some products were taken out of the catalog | `productIds` |
| 409 | `ABOVE_MAX_PER_ORDER` | Some quantities are above the product's limit now | `products` |
| 409 | `OUT_OF_STOCK` | The store has too few of some products; each one is listed | `shortages`: `productId`, `requested`, `available` |
| 409 | `CHECKOUT_IN_PROGRESS` | Another checkout of the same customer started at the same moment | |

A customer has at most one checkout holding items; a new checkout releases the previous one. A checkout becomes at
most one order, so placing the same checkout again answers 200 with the same order.

An order moves one step at a time: CONFIRMED, PICKING, PACKED, OUT_FOR_DELIVERY, DELIVERED. The store moves it up to
PACKED, which takes its units out of stock, and the rider moves it on when picking it up and handing it over. An
online order starts at PAYMENT_PENDING; only its payment moves it, to CONFIRMED when the gateway captured the money or
to CANCELLED when nobody paid in 10 minutes. An order can be cancelled while CONFIRMED or PICKING; its units go back
to the store and an online payment is refunded. Each order carries its `history` of statuses (store staff also see who made
each change) and a `promisedBy` time from the delivery estimate at checkout.

## payment

| Method | Path | Who | What it does | Errors |
|---|---|---|---|---|
| POST | `/api/v1/payments/webhooks/razorpay` | Razorpay signature | Payment and refund events from Razorpay | `INVALID_SIGNATURE` |
| POST | `/api/v1/payments/webhooks/stripe` | Stripe signature | Payment and refund events from Stripe | `INVALID_SIGNATURE` |
| POST | `/api/v1/payments/webhooks/simulated` | simulated gateway signature | The same events from the simulated gateway, for local runs and tests | `INVALID_SIGNATURE` |
| GET | `/api/v1/admin/payments?orderId=` | platform admin | An order's online payment | `PAYMENT_NOT_FOUND` |
| GET | `/api/v1/admin/refunds?page=&size=` | platform admin | Refunds that failed, the oldest failure first | |
| GET | `/api/v1/admin/refunds/{refundId}` | platform admin | One refund | `REFUND_NOT_FOUND` |
| POST | `/api/v1/admin/refunds/{refundId}/retry` | platform admin | Sends a failed refund again | `REFUND_NOT_FOUND`, `REFUND_NOT_FAILED` |

An online order gets one payment, opened at the gateway set by `PAYMENT_GATEWAY` (RAZORPAY, STRIPE or SIMULATED), or
at a fallback gateway when that one is down. The payment remembers its gateway, and everything later for it goes
there. Its status is PENDING, then PAID, EXPIRED or CANCELLED. A failed attempt, such as a declined card, keeps it
PENDING so the customer can try again. A job checks payments whose time ran out with their gateway first, so a payment
whose webhook was lost still becomes PAID. A capture that arrives after the payment ended is kept with
`paidAfterEnd: true` and refunded.

The webhooks carry no access token. Each checks its gateway's signature: `X-Razorpay-Signature` (hex HMAC-SHA256 of
the raw body), `Stripe-Signature` (`t` and `v1`, at most 5 minutes old) or, for the simulated gateway,
`X-Webhook-Timestamp` and `X-Webhook-Signature` (hex HMAC-SHA256 of `timestamp + "." + body` with
`PAYMENT_WEBHOOK_SECRET`, at most 5 minutes old). Apart from a bad signature or body, a webhook always answers 200 so
the gateway stops sending it, with `outcome` APPLIED, DUPLICATE (an event id seen before) or IGNORED.

## delivery

| Method | Path | Who | What it does | Errors |
|---|---|---|---|---|
| GET | `/api/v1/deliveries/estimate?latitude=&longitude=` | public | Whether a location is served, and how soon an order placed now would arrive | |
| GET | `/api/v1/orders/{orderId}/delivery` | customer | Whether a rider has the order yet and, while on the way, where the rider last was | `DELIVERY_NOT_FOUND` |
| GET | `/api/v1/riders/me` | rider | The rider's store and shift status | `RIDER_NOT_FOUND` |
| POST | `/api/v1/riders/me/shift/start` | rider | Starts a shift; the rider becomes AVAILABLE and can be given an order | `RIDER_NOT_FOUND` |
| POST | `/api/v1/riders/me/shift/end` | rider | Ends the shift; the rider becomes OFF_DUTY | `RIDER_NOT_FOUND`, `RIDER_ON_DELIVERY` |
| POST | `/api/v1/riders/me/location` | rider | Where the rider is now, sent every few seconds during a shift. 204 | `RIDER_NOT_FOUND` |
| GET | `/api/v1/riders/me/delivery` | rider | The order the rider is carrying: store, address, items, cash to collect | `NO_CURRENT_DELIVERY` |
| POST | `/api/v1/riders/me/deliveries/{orderId}/pickup` | rider | Picks the order up; it becomes OUT_FOR_DELIVERY | `DELIVERY_NOT_FOUND`, `DELIVERY_STATUS_NOT_ALLOWED` |
| POST | `/api/v1/riders/me/deliveries/{orderId}/deliver` | rider | Hands it over; it becomes DELIVERED and the rider AVAILABLE | `DELIVERY_NOT_FOUND`, `DELIVERY_STATUS_NOT_ALLOWED` |
| GET | `/api/v1/admin/stores/{storeId}/riders` | store staff | The store's riders and whether each is on a shift | |
| PUT | `/api/v1/admin/stores/{storeId}/riders/{accountId}` | store staff | Adds an account with the RIDER role to the store | `STORE_NOT_FOUND`, `NOT_A_RIDER`, `RIDER_AT_ANOTHER_STORE` |
| DELETE | `/api/v1/admin/stores/{storeId}/riders/{accountId}` | store staff | Removes the rider from the store. 204 | `RIDER_NOT_FOUND` |
| GET | `/api/v1/admin/deliveries?storeId=` | store staff | The store's deliveries that are not done, the earliest packed first | |

A job gives each packed order to a free rider of its store, the order packed first going first. The location and
order delivery endpoints run on `tracking-server` when the backend is split.

## live-updates

| Method | Path | Who | What it does | Errors |
|---|---|---|---|---|
| GET | `/api/v1/orders/{orderId}/updates` | customer | A server-sent event stream of the order's status and its rider's location. 204 when the order is finished and the caller has seen its end | `ORDER_NOT_FOUND` |
| GET | `/api/v1/riders/me/updates` | rider | A stream that tells the rider when they are given an order | |
| GET | `/api/v1/admin/orders/updates?storeId=` | store staff | A stream of the store's orders as they change | `STORE_NOT_RUN_BY_CALLER` |

All three can answer 429 `TOO_MANY_STREAMS` (5 open streams per account) and 503 `LIVE_UPDATES_NOT_READY` or
`LIVE_UPDATES_FULL` with `Retry-After`. A stream ends when the access token expires or after 30 minutes; the client
then connects again with `Last-Event-ID` to get what it missed.

## audit

| Method | Path | Who | What it does | Errors |
|---|---|---|---|---|
| GET | `/api/v1/admin/audit-records` | platform admin | Searches the audit log of staff and account actions, by who, what, target and time, newest first, with a cursor | `INVALID_CURSOR`, `INVALID_TIME_RANGE`, `TARGET_TYPE_REQUIRED` |

## messaging

| Method | Path | Who | What it does | Errors |
|---|---|---|---|---|
| GET | `/api/v1/admin/dead-letters?page=&size=` | platform admin | Kafka messages a consumer gave up on and that were not sent again yet, newest first | |
| GET | `/api/v1/admin/dead-letters/{deadLetterId}` | platform admin | One of them | `DEAD_LETTER_NOT_FOUND` |
| POST | `/api/v1/admin/dead-letters/{deadLetterId}/replay` | platform admin | Sends it to its topic again | `DEAD_LETTER_NOT_FOUND`, `DEAD_LETTER_ALREADY_REPLAYED`, `KAFKA_UNAVAILABLE` (503) |

## Actuator

`/actuator/health` and `/actuator/info` are public. Every other actuator endpoint needs the PLATFORM_ADMIN role. In
Docker and production the actuator runs on a separate management port that is not published to the internet, where
Prometheus scrapes `/actuator/prometheus`.
