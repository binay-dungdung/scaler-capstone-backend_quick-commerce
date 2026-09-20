# High-Level Design

---

## 1. System Context (C4 Level 1)

```mermaid
C4Context
    title Quick Commerce Backend — System Context

    Person(customer, "Customer", "Browses, carts, checks out, tracks orders")
    Person(rider, "Delivery Partner", "Goes on shift, accepts trips, emits GPS")
    Person(picker, "Store Operator / Picker", "Confirms picks, receives stock, marks damage")
    Person(catalogAdmin, "Catalog Admin", "Manages products, categories, price books")
    Person(campaignMgr, "Campaign Manager", "Configures and activates flash sales")
    Person(sre, "Platform Operator (SRE)", "Health, metrics, topology")

    System(qcb, "Quick Commerce Backend", "The system this document describes")

    System_Ext(psp, "Mock Payment Gateway", "Simulated PSP — deterministic seeded fault injection (ADR-0022)")
    System_Ext(channel, "Mock Notification Channel", "Log-only stand-in for email/SMS/push")

    Rel(customer, qcb, "Browses, orders, tracks", "HTTPS/JSON")
    Rel(rider, qcb, "Shift, GPS, delivery status", "HTTPS/JSON")
    Rel(picker, qcb, "Pick confirmation, stock ops", "HTTPS/JSON")
    Rel(catalogAdmin, qcb, "Manages catalog", "HTTPS/JSON")
    Rel(campaignMgr, qcb, "Manages campaigns", "HTTPS/JSON")
    Rel(sre, qcb, "Observes, operates", "HTTPS/JSON")
    Rel(qcb, psp, "Authorizes/refunds payment", "HTTPS/JSON")
    Rel(qcb, channel, "Sends notification", "in-process today — see §4")
```
