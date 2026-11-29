# API 03 – Orders (part 1: list, details, start picking)

🇬🇧 **English** · 🇩🇪 [Deutsch](03-orders.de.md) · 🇹🇷 [Türkçe](03-orders.tr.md)

The first part of the order API: the order list with status tabs ([US-07](../analysis/03-user-stories.md)), the order details ([US-08](../analysis/03-user-stories.md)) and the first step of the branch, *start picking* ([US-09](../analysis/03-user-stories.md)). Statuses and allowed changes: [04 – Order process §1 – §3](../analysis/04-order-process.md). Code: [`backend/src/main/java/com/vetispilot/order`](../../backend/src/main/java/com/vetispilot/order).

## 1. Endpoints
| Method | Path | What it does |
|---|---|---|
| GET | `/api/v1/orders?channel=HTGO&tab=PENDING` | one tab of the order list plus the numbers on all tabs; without `channel` both channels |
| GET | `/api/v1/orders/{id}` | order details: lines (name, size, quantity, price), total, customer note, status history |
| POST | `/api/v1/orders/{id}/start` | start picking: `PENDING` → `PICKING` |

All endpoints need the login token; the branch comes from the token, an order of another branch answers 404.

**List answer (shortened)**
```json
{"tab": "PENDING",
 "counts": {"PENDING": 3, "PICKING": 1, "READY": 1, "ALL": 7, "CANCELLED": 1},
 "orders": [{"id": 20, "orderNo": "HT-10481", "splitPart": null, "channel": "HTGO", "status": "PENDING",
             "receivedAt": "…", "waitingMinutes": 13, "itemCount": 5, "total": 8.15}]}
```

## 2. Rules
| Rule | Why |
|---|---|
| Tabs **Pending · Picking · Ready · All · Cancelled**; *Pending* opens first | US-07 |
| *Pending* is sorted **oldest first**, all other tabs newest first | the order that has waited longest is done first |
| `waitingMinutes` only for *Pending* orders | basis for the waiting levels and reminders (US-42, US-43) |
| *Start picking* works only on a *Pending* order, otherwise 409 `WRONG_STATUS` | allowed status changes (04 §3) |
| Two employees click at the same moment → exactly one wins, the other gets 409 | the database changes the row only `WHERE status = 'PENDING'` |
| Every change: a row in `order_status_history` (who, when, from, to) and `ORDER_PICKING_STARTED` in the audit log | US-08, rule R4 |
| Unknown tab → 400 `UNKNOWN_TAB`; order not in this branch → 404 `ORDER_NOT_FOUND` | clear error codes for the panel |

## 3. Demo data
[`db/demo/V5__demo_orders.sql`](../../backend/src/main/resources/db/demo/V5__demo_orders.sql) adds 11 orders (7 HTGO, 4 GK) in every status, with lines at the catalog price, customer notes and a status history (received from the channel, started by Nadia, ready by Lukas, on the way and delivered by the channel, cancelled by Mira because the branch was overloaded). The times are counted back from the moment the data is loaded.

## 4. Tests
- `OrderServiceTest` – 6 tests: default tab and tab numbers, *All* without filter, waiting time only for *Pending*, unknown tab, other branch, start picking with history and audit, second click → 409.
- `OrderControllerTest` – 4 tests: login needed, JSON of the list, 409, 404.
- Tried on PostgreSQL: HTGO list (3 pending, oldest first), details of HT-10481 with three lines, start picking → *Picking by Nadia Brenner* in the history, second start → 409, GK numbers, unknown tab → 400.

## 5. The panel uses this API
In server mode ([API 01 §6](01-login.md)) the order screens show the **real orders** of the branch instead of the sample orders:

- After the login the panel loads all orders, then asks every **5 seconds**. A new waiting order – e.g. one sent with [`tools/SendChannelOrder.java`](../../tools/SendChannelOrder.java) – rings the channel's sound and shows the banner *New order · GK Market*.
- Times are real (Berlin time); the waiting levels (*waiting, late, very late*) count from the real arrival.
- **Accept** calls `POST /orders/{id}/start`; the row moves to *Picking* only after the server said yes. If a colleague was faster, the panel says so and reloads.
- The order window shows the customer note. Calls, *Ready* and *Cancel* are saved too ([API 05](05-ready-and-calls.md), [API 06](06-cancel.md)).

Tried in the browser: Nadia logged in → 6 waiting HTGO orders incl. HT-10501 sent from PowerShell → GK-55140 sent while the panel was open → banner within 5 seconds → *Accept* → database: `PICKING`, history *Nadia Brenner*.

## 6. Next parts
Signed orders from the channels are done ([API 04](04-channel-orders.md)). Still to come: *Ready* with amount protection and bags (US-10, US-44, US-45), cancellation with the call rules (US-12) – done in [API 05](05-ready-and-calls.md) and [API 06](06-cancel.md); split orders in [API 04 §5](04-channel-orders.md).
