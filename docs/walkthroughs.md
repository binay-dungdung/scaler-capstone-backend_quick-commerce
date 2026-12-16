# API walkthroughs

End-to-end stories through the public API, from an empty database to a delivered order, a refunded payment and a
deleted account. Each one is a folder under **Walkthroughs** in the Postman collection
(`postman/quick-commerce.postman_collection.json`), and every step checks the answer, so the same stories run as an
automated check with `postman/run.sh`. How to run them is in `postman/README.md`.

The stories share one cast, all using the `example.com` addresses from the environment:

| Who | Email | Roles |
|---|---|---|
| Platform admin | `binay.admin@example.com` | CUSTOMER, PLATFORM_ADMIN |
| Store operator | `binay.operator@example.com` | CUSTOMER, STORE_OPERATOR, runs the Indiranagar store |
| Rider | `binay.rider@example.com` | CUSTOMER, RIDER, rides for the Indiranagar store |
| Customer | `binay@example.com` | CUSTOMER, lives about 750 m from the store |

Each folder uses what the folders before it saved (tokens, store, products, orders), so run them in order. The
"As" column names the token a step sends; `-` means no token. Steps that read Mailpit call Mailpit's API at
`mailpitUrl`, not the app: they pick the link out of the email the app sent, the way a person would click it.

Steps that wait for background work (an email, the rider assignment job, the refund sender, a Kafka consumer) ask
again every second or so until it is done, up to about a minute. That needs a collection run (Postman's Runner or
newman); when sending by hand, press Send again.

## 1. Platform admin signs up

Checks the server is up on an empty database, then signs the first platform admin up through the normal sign-up
(email link read from Mailpit).

**Before the next folder**, give the account the PLATFORM_ADMIN role. Nobody can grant the first admin role through
the API, so it is one SQL statement on the database (`postman/run.sh` does this for you):

```shell
docker compose -f postman/compose.yaml exec -T postgres psql -U quick_commerce -d quick_commerce \
  -c "INSERT INTO identity.account_roles (account_id, role)
      SELECT id, 'PLATFORM_ADMIN' FROM identity.accounts WHERE email = 'binay.admin@example.com'
      ON CONFLICT DO NOTHING"
```

| # | Step | As | Request | Checks and notes |
|---|---|---|---|---|
| 1 | Check the public key set | - | `GET /.well-known/jwks.json` | answers 200; has a signing key |
| 2 | Check nothing serves the walkthrough area yet | - | `GET /api/v1/stores/serving?latitude={{homeLatitude}}&longitude={{homeLongitude}}` | answers 200; the database is empty (no store serves here yet). The walkthroughs add a store, products and accounts with fixed names, so they need an empty database. |
| 3 | Register the admin | - | `POST /api/v1/auth/register` | answers 202 |
| 4 | Read the admin's confirmation email | - | `Mailpit GET /api/v1/message/latest?query=to:"{{adminEmail}}" subject:"Confirm your email"` | the email has the link. Mailpit's API, not the app: the link the app emailed. |
| 5 | Confirm the admin's email | - | `POST /api/v1/auth/register/confirm` | answers 201 |

## 2. Admin sets up a store and its catalog

The platform admin logs in again (roles go into the token at login), adds a dark store open all week, a category
with a subcategory, three products, and stock.

| # | Step | As | Request | Checks and notes |
|---|---|---|---|---|
| 1 | Log in as the admin | - | `POST /api/v1/auth/login` | answers 200 |
| 2 | Check the admin role | admin | `GET /api/v1/accounts/me` | answers 200; is a platform admin |
| 3 | Add the dark store | admin | `POST /api/v1/admin/stores` | answers 201; has a Location header |
| 4 | Read the store back | admin | `GET /api/v1/admin/stores/:storeId` | answers 200; is open all week |
| 5 | Add the Dairy category | admin | `POST /api/v1/admin/categories` | answers 201 |
| 6 | Add the Milk subcategory | admin | `POST /api/v1/admin/categories` | answers 201 |
| 7 | Adding Milk again is refused | admin | `POST /api/v1/admin/categories` | answers 409; code is CATEGORY_NAME_TAKEN. Names are unique under one parent, ignoring case. Errors are RFC 9457 problem details with a `code`. |
| 8 | Add Amul Taaza milk | admin | `POST /api/v1/admin/products` | answers 201 |
| 9 | Add Amul Gold milk | admin | `POST /api/v1/admin/products` | answers 201 |
| 10 | Add Nandini milk | admin | `POST /api/v1/admin/products` | answers 201 |
| 11 | A price above the MRP is refused | admin | `POST /api/v1/admin/products` | answers 400; code is PRICE_ABOVE_MRP |
| 12 | Receive Amul Taaza stock | admin | `POST /api/v1/admin/inventory/receipts` | answers 200; 40 available |
| 13 | Receive Amul Gold stock | admin | `POST /api/v1/admin/inventory/receipts` | answers 200; 20 available |
| 14 | Receive Nandini stock | admin | `POST /api/v1/admin/inventory/receipts` | answers 200; 30 available |
| 15 | Check the search index | admin | `GET /api/v1/admin/search/index` | answers 200. Shows whether search runs on Elasticsearch (`SEARCH_INDEX_ENABLED=true`) or on Postgres. |

## 3. Admin adds a store operator and a rider

Two staff members sign up like customers. The admin grants their roles, makes one the store's operator and adds the
other as the store's rider. Both log in again to get the role in their token; the rider starts a shift.

| # | Step | As | Request | Checks and notes |
|---|---|---|---|---|
| 1 | Register the operator | - | `POST /api/v1/auth/register` | answers 202 |
| 2 | Read the operator's confirmation email | - | `Mailpit GET /api/v1/message/latest?query=to:"{{operatorEmail}}" subject:"Confirm your email"` | the email has the link. Mailpit's API, not the app: the link the app emailed. |
| 3 | Confirm the operator's email | - | `POST /api/v1/auth/register/confirm` | answers 201 |
| 4 | Register the rider | - | `POST /api/v1/auth/register` | answers 202 |
| 5 | Read the rider's confirmation email | - | `Mailpit GET /api/v1/message/latest?query=to:"{{riderEmail}}" subject:"Confirm your email"` | the email has the link. Mailpit's API, not the app: the link the app emailed. |
| 6 | Confirm the rider's email | - | `POST /api/v1/auth/register/confirm` | answers 201 |
| 7 | Find the operator's account | admin | `GET /api/v1/admin/accounts?email={{operatorEmail}}` | answers 200 |
| 8 | Find the rider's account | admin | `GET /api/v1/admin/accounts?email={{riderEmail}}` | answers 200 |
| 9 | Assigning a customer as operator is refused | admin | `PUT /api/v1/admin/stores/:storeId/operators/:operatorId` | answers 409; code is NOT_A_STORE_OPERATOR |
| 10 | Grant STORE_OPERATOR | admin | `PUT /api/v1/admin/accounts/:operatorId/roles/STORE_OPERATOR` | answers 200; holds the role |
| 11 | Make them the store's operator | admin | `PUT /api/v1/admin/stores/:storeId/operators/:operatorId` | answers 200 |
| 12 | List the store's operators | admin | `GET /api/v1/admin/stores/:storeId/operators` | answers 200; lists the operator |
| 13 | Grant RIDER | admin | `PUT /api/v1/admin/accounts/:riderId/roles/RIDER` | answers 200 |
| 14 | See the rider's role changes | admin | `GET /api/v1/admin/accounts/:riderId/role-changes` | answers 200; one grant |
| 15 | Log in as the operator | - | `POST /api/v1/auth/login` | answers 200 |
| 16 | Operator lists the stores they run | operator | `GET /api/v1/admin/my-stores` | answers 200; runs the walkthrough store |
| 17 | Operator adds the rider to the store | operator | `PUT /api/v1/admin/stores/:storeId/riders/:riderId` | answers 200 |
| 18 | Operator lists the store's riders | operator | `GET /api/v1/admin/stores/:storeId/riders` | answers 200; one rider |
| 19 | Operator writes off a damaged pack | operator | `POST /api/v1/admin/inventory/write-offs` | answers 200; 29 left |
| 20 | Operator reads the stock movements | operator | `GET /api/v1/admin/inventory/movements?storeId={{storeId}}&productId={{product3Id}}` | answers 200; receipt and write-off |
| 21 | Log in as the rider | - | `POST /api/v1/auth/login` | answers 200 |
| 22 | Rider reads their profile | rider | `GET /api/v1/riders/me` | answers 200; off duty |
| 23 | Rider starts a shift | rider | `POST /api/v1/riders/me/shift/start` | answers 200; available |

## 4. Visitor browses

No login: the serving store, delivery estimate, catalog, search and stock.

| # | Step | As | Request | Checks and notes |
|---|---|---|---|---|
| 1 | Find the serving store | - | `GET /api/v1/stores/serving?latitude={{homeLatitude}}&longitude={{homeLongitude}}` | answers 200; the walkthrough store serves home |
| 2 | Somewhere far away is not served | - | `GET /api/v1/stores/serving?latitude=12.2958&longitude=76.6394` | answers 200; NOT_SERVICEABLE |
| 3 | Estimate delivery time | - | `GET /api/v1/deliveries/estimate?latitude={{homeLatitude}}&longitude={{homeLongitude}}` | answers 200 |
| 4 | List categories | - | `GET /api/v1/categories` | answers 200 |
| 5 | List the milk products | - | `GET /api/v1/categories/:subcategoryId/products` | answers 200; three products |
| 6 | Get a product | - | `GET /api/v1/products/:productId` | answers 200 |
| 7 | Search for amul milk | - | `GET /api/v1/products/search?q=amul mil&storeId={{storeId}}` | answers 200; finds both Amul milks |
| 8 | Suggest as the customer types | - | `GET /api/v1/products/suggest?q=nand&storeId={{storeId}}` | answers 200 |
| 9 | Check availability | - | `GET /api/v1/stores/:storeId/availability?productIds={{productId}}&productIds={{product2Id}}` | answers 200 |

## 5. Customer orders, cash on delivery

A customer signs up, fills the cart, checks out (which holds the stock) and places a cash-on-delivery order, which is
confirmed at once.

| # | Step | As | Request | Checks and notes |
|---|---|---|---|---|
| 1 | Register the customer | - | `POST /api/v1/auth/register` | answers 202 |
| 2 | Read the customer's confirmation email | - | `Mailpit GET /api/v1/message/latest?query=to:"{{customerEmail}}" subject:"Confirm your email"` | the email has the link. Mailpit's API, not the app: the link the app emailed. |
| 3 | Confirm the customer's email | - | `POST /api/v1/auth/register/confirm` | answers 201 |
| 4 | Read my account | customer | `GET /api/v1/accounts/me` | answers 200; a customer |
| 5 | A customer cannot add stores | customer | `POST /api/v1/admin/stores` | answers 403 |
| 6 | Put 2 Amul Taaza in the cart | customer | `PUT /api/v1/cart/items/:productId` | answers 200 |
| 7 | Put 1 Amul Gold in the cart | customer | `PUT /api/v1/cart/items/:product2Id` | answers 200 |
| 8 | Put 1 Nandini in the cart | customer | `PUT /api/v1/cart/items/:product3Id` | answers 200 |
| 9 | Take the Nandini out again | customer | `DELETE /api/v1/cart/items/:product3Id` | answers 200; two lines left |
| 10 | More than the per-order limit is refused | customer | `PUT /api/v1/cart/items/:productId` | answers 400; code is ABOVE_MAX_PER_ORDER |
| 11 | Read the cart | customer | `GET /api/v1/cart` | answers 200; 2 x 27 + 68 = 122 |
| 12 | Start checkout | customer | `POST /api/v1/checkouts` | answers 201; has a delivery estimate |
| 13 | Place the order | customer | `POST /api/v1/orders` | answers 201; confirmed |
| 14 | Placing it again returns the same order | customer | `POST /api/v1/orders` | answers 200; same order. The checkout id is the idempotency key, so a retry after a lost answer never orders twice. |
| 15 | Read the order | customer | `GET /api/v1/orders/:orderId` | answers 200; has a promised time |
| 16 | List my orders | customer | `GET /api/v1/orders` | answers 200; one order |
| 17 | Read the confirmation email | - | `Mailpit GET /api/v1/message/latest?query=to:"{{customerEmail}}" subject:"confirmed"` | an order email. Order emails go out through Kafka (topic ordering.order-events) and the email outbox. |

## 6. Store packs the order

The operator sees the new order, picks it and packs it. Packing hands it to delivery.

| # | Step | As | Request | Checks and notes |
|---|---|---|---|---|
| 1 | List new orders | operator | `GET /api/v1/admin/orders?storeId={{storeId}}&status=CONFIRMED` | answers 200; the customer's order is there |
| 2 | Start picking | operator | `POST /api/v1/admin/orders/:orderId/status` | answers 200 |
| 3 | The store cannot mark it delivered | operator | `POST /api/v1/admin/orders/:orderId/status` | answers 409; code is STATUS_CHANGE_NOT_ALLOWED. Only the rider moves an order on after packing. |
| 4 | Pack it | operator | `POST /api/v1/admin/orders/:orderId/status` | answers 200 |
| 5 | The customer can no longer cancel | customer | `POST /api/v1/orders/:orderId/cancel` | answers 409; code is STATUS_CHANGE_NOT_ALLOWED |

## 7. Rider delivers it

Delivery assigns the packed order to the rider on shift who has waited longest (a background job, every 15 seconds by
default). The rider picks it up, sends their location on the way and delivers it; the customer follows along.

| # | Step | As | Request | Checks and notes |
|---|---|---|---|---|
| 1 | Rider waits for the delivery | rider | `GET /api/v1/riders/me/delivery` | answers 200; the customer's order; the store to pick it up from; cash to collect. Polls until the assignment job picks the rider: up to 60 seconds in a collection run. |
| 2 | Store sees the active delivery | operator | `GET /api/v1/admin/deliveries?storeId={{storeId}}` | answers 200 |
| 3 | Customer tracks the order | customer | `GET /api/v1/orders/:orderId/delivery` | answers 200; assigned |
| 4 | The rider cannot end the shift now | rider | `POST /api/v1/riders/me/shift/end` | answers 409; code is RIDER_ON_DELIVERY |
| 5 | Rider picks the order up | rider | `POST /api/v1/riders/me/deliveries/:orderId/pickup` | answers 200 |
| 6 | Rider sends a location on the way | rider | `POST /api/v1/riders/me/location` | answers 204 |
| 7 | Customer sees the rider on the map | customer | `GET /api/v1/orders/:orderId/delivery` | answers 200; picked up; shows the rider. Locations travel through Kafka (topic delivery.rider-locations). |
| 8 | Customer's order is out for delivery | customer | `GET /api/v1/orders/:orderId` | answers 200; OUT_FOR_DELIVERY |
| 9 | Rider delivers | rider | `POST /api/v1/riders/me/deliveries/:orderId/deliver` | answers 200 |
| 10 | Customer's order is delivered | customer | `GET /api/v1/orders/:orderId` | answers 200; DELIVERED; full history |

## 8. Customer pays online

An ONLINE order waits in PAYMENT_PENDING with the gateway's checkout details for the app. The customer pays on the
gateway's screen and the gateway tells the server through a signed webhook. Here the simulated gateway stands in
(`PAYMENT_SIMULATED_ENABLED=true`); the pre-request script signs the webhook with `webhookSecret`.

| # | Step | As | Request | Checks and notes |
|---|---|---|---|---|
| 1 | Put 1 Amul Gold in the cart | customer | `PUT /api/v1/cart/items/:product2Id` | answers 200 |
| 2 | Start checkout | customer | `POST /api/v1/checkouts` | answers 201 |
| 3 | Place the order, paying online | customer | `POST /api/v1/orders` | answers 201; waits for payment; has the gateway checkout |
| 4 | Open the payment screen again | customer | `POST /api/v1/orders/:onlineOrderId/payment` | answers 200; same gateway order. What the app calls when the customer comes back to pay. The gateway order is reused. |
| 5 | The store cannot start an unpaid order | operator | `POST /api/v1/admin/orders/:onlineOrderId/status` | answers 409; code is STATUS_CHANGE_NOT_ALLOWED |
| 6 | An unsigned webhook is refused | - | `POST /api/v1/payments/webhooks/simulated` | answers 401; code is INVALID_SIGNATURE |
| 7 | Gateway says the payment was captured | - | `POST /api/v1/payments/webhooks/simulated` | answers 200; applied |
| 8 | The same webhook again changes nothing | - | `POST /api/v1/payments/webhooks/simulated` | answers 200; a duplicate. Gateways send webhooks at least once; the event id makes a repeat harmless. |
| 9 | The order is confirmed | customer | `GET /api/v1/orders/:onlineOrderId` | answers 200; CONFIRMED; PAID |
| 10 | Admin reads the payment | admin | `GET /api/v1/admin/payments?orderId={{onlineOrderId}}` | answers 200; PAID |

## 9. Customer cancels a paid order and gets a refund

Cancelling a paid order refunds it in full. A background job sends the refund to the gateway (every 30 seconds by
default); the gateway answers later through a webhook. Here the first try fails at the bank, the platform admin sends
it again, and the second round succeeds.

| # | Step | As | Request | Checks and notes |
|---|---|---|---|---|
| 1 | Customer cancels the paid order | customer | `POST /api/v1/orders/:onlineOrderId/cancel` | answers 200; CANCELLED |
| 2 | Wait for the refund to reach the gateway | admin | `GET /api/v1/admin/payments?orderId={{onlineOrderId}}` | answers 200; refund PROCESSING |
| 3 | Gateway says the refund failed | - | `POST /api/v1/payments/webhooks/simulated` | answers 200; applied |
| 4 | Admin lists failed refunds | admin | `GET /api/v1/admin/refunds` | answers 200; the refund is there |
| 5 | Admin reads the refund | admin | `GET /api/v1/admin/refunds/:refundId` | answers 200; FAILED with the reason |
| 6 | Admin sends it again | admin | `POST /api/v1/admin/refunds/:refundId/retry` | answers 200 |
| 7 | Wait for the second round to reach the gateway | admin | `GET /api/v1/admin/payments?orderId={{onlineOrderId}}` | answers 200; refund PROCESSING |
| 8 | Gateway says the refund went through | - | `POST /api/v1/payments/webhooks/simulated` | answers 200; applied |
| 9 | Customer sees the refund | customer | `GET /api/v1/orders/:onlineOrderId` | answers 200; REFUNDED |

## 10. Customer manages the account

Token refresh and reuse detection, logging out, a forgotten password and deleting the account.

| # | Step | As | Request | Checks and notes |
|---|---|---|---|---|
| 1 | Refresh the tokens | - | `POST /api/v1/auth/refresh` | answers 200 |
| 2 | Reusing the old refresh token ends the session | - | `POST /api/v1/auth/refresh` | answers 401; code is INVALID_REFRESH_TOKEN. A refresh token that comes back after it was used looks stolen, so the whole session ends. |
| 3 | The new tokens no longer work either | customer | `GET /api/v1/accounts/me` | answers 401 |
| 4 | Log in as the customer | - | `POST /api/v1/auth/login` | answers 200 |
| 5 | Log out this device | customer | `POST /api/v1/auth/logout` | answers 204 |
| 6 | A wrong password is refused | - | `POST /api/v1/auth/login` | answers 401; code is INVALID_CREDENTIALS |
| 7 | Ask for a password reset link | - | `POST /api/v1/auth/password-reset` | answers 202 |
| 8 | Read the password reset email | - | `Mailpit GET /api/v1/message/latest?query=to:"{{customerEmail}}" subject:"Reset your Quick Commerce password"` | the email has the link |
| 9 | Set a new password | - | `POST /api/v1/auth/password-reset/confirm` | answers 204 |
| 10 | The old password no longer works | - | `POST /api/v1/auth/login` | answers 401; code is INVALID_CREDENTIALS |
| 11 | Log in as the customer | - | `POST /api/v1/auth/login` | answers 200 |
| 12 | Log in on a second device | - | `POST /api/v1/auth/login` | answers 200 |
| 13 | Log out every device | customer | `POST /api/v1/auth/logout-all` | answers 204 |
| 14 | Log in as the customer | - | `POST /api/v1/auth/login` | answers 200 |
| 15 | Delete my account | customer | `DELETE /api/v1/accounts/me` | answers 204. Needs a login in the last 10 minutes and no open orders. |
| 16 | The deleted account cannot log in | - | `POST /api/v1/auth/login` | answers 401; code is INVALID_CREDENTIALS |

## 11. Admin checks the platform

The rider ends the shift; the admin reads the audit log, the dead letters (Kafka messages a consumer gave up on) and
the search index, then takes the rider role away, which also takes the rider off the store.

| # | Step | As | Request | Checks and notes |
|---|---|---|---|---|
| 1 | Rider ends the shift | rider | `POST /api/v1/riders/me/shift/end` | answers 200; off duty |
| 2 | Audit log: roles granted | admin | `GET /api/v1/admin/audit-records?action=account.role-granted` | answers 200; both grants. Audit records travel through Kafka (topic audit.records), so they can take a moment. |
| 3 | Audit log: everything done to the customer's account | admin | `GET /api/v1/admin/audit-records?targetType=account&targetId={{customerId}}` | answers 200; from sign-up to deletion |
| 4 | List dead letters | admin | `GET /api/v1/admin/dead-letters` | answers 200 |
| 5 | Read the search index status | admin | `GET /api/v1/admin/search/index` | answers 200 |
| 6 | Take the rider role away | admin | `DELETE /api/v1/admin/accounts/:riderId/roles/RIDER` | answers 200 |
| 7 | The rider is off the store | admin | `GET /api/v1/admin/stores/:storeId/riders` | answers 200; no riders |
| 8 | The rider's session ended | rider | `GET /api/v1/riders/me` | answers 401. Revoking a role ends every session, so the old token stops working at once. |
| 9 | Admin deletes the operator's account | admin | `DELETE /api/v1/admin/accounts/:operatorId` | answers 200; no email or roles left. Staff accounts can be deleted; a platform admin cannot (409 `CANNOT_DELETE_PLATFORM_ADMIN`). |

## 12. By hand: log in with an SMS code

Not part of `postman/run.sh`: the code arrives by SMS. Locally (`SMS_SENDER=log`), start the server with
`LOGGING_LEVEL_COM_BINAYDUNGDUNG_QUICKCOMMERCE_NOTIFICATION_SMS=DEBUG`, send the code, copy the six digits from the
server log into the `smsCode` variable, then send the next request.

| # | Step | As | Request | Checks and notes |
|---|---|---|---|---|
| 1 | Send a login code | - | `POST /api/v1/auth/otp` | answers 202 |
| 2 | Sign up with the code | - | `POST /api/v1/auth/otp/login` | answers 200 or 201. 201 creates a phone-only customer account; 200 logs in to the account that has the number. |
| 3 | Read the phone account | phone | `GET /api/v1/accounts/me` | answers 200 |
