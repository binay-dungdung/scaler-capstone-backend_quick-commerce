# API Design


---

## Endpoints, by module

### `identity` — `/api/v1/auth`
| Method | Path | Auth | Purpose |
|---|---|---|---|
| POST | `/register` | none |  |
| POST | `/login` | none |  |
| POST | `/refresh` | none | Rotates a refresh token; reuse detection revokes the whole family (`docs/security.md` §2) |
| POST | `/logout-all` | authenticated | Revokes every refresh token in the caller's own family |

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
| POST | `/api/v1/admin/stores` | CATALOG_ADMIN/PLATFORM_ADMIN | Register a dark store |
| GET | `/api/v1/stores/resolve` | none | serviceability — radius-based |
| GET | `/api/v1/stores/{id}` | none | |

### `catalog`
| Method | Path | Auth | Purpose |
|---|---|---|---|
| POST | `/api/v1/admin/categories` | CATALOG_ADMIN/PLATFORM_ADMIN | |
| POST | `/api/v1/admin/products` | CATALOG_ADMIN/PLATFORM_ADMIN | |
| GET | `/api/v1/categories` | none | |
| GET | `/api/v1/categories/{categoryId}/products` | none | |
| GET | `/api/v1/products/search?q=` | none | |
| GET | `/api/v1/products/{id}` | none | |

### `inventory`
| Method | Path | Auth | Purpose |
|---|---|---|---|
| POST | `/api/v1/inventory/reservations` | authenticated |  |
| POST | `/api/v1/inventory/reservations/{id}/confirm` | authenticated | |
| POST | `/api/v1/inventory/reservations/{id}/release` | authenticated | |
| POST | `/api/v1/admin/inventory/receive` | STORE_OPERATOR/PLATFORM_ADMIN | |
| POST | `/api/v1/admin/inventory/damage` | STORE_OPERATOR/PLATFORM_ADMIN | |
| GET | `/api/v1/admin/inventory/stock?storeId=&productId=` | STORE_OPERATOR/PLATFORM_ADMIN | |

### `cart` — `/api/v1/cart`
| Method | Path | Auth | Purpose |
|---|---|---|---|
| GET | `` | authenticated | |


### `ordering` — `/api/v1/orders`


### `payment` — `/api/v1/payments`
| Method | Path | Auth | Purpose |
|---|---|---|---|
| POST | `/authorize` | authenticated | Also callable directly for inspection — `ordering` already calls this in-process (ADR-0023) |
| POST | `/{id}/capture` | authenticated | |
| POST | `/{id}/refund` | authenticated | |
| GET | `/{id}` | authenticated | |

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


