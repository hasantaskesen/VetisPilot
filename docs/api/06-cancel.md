# API 06 – Cancellation by the branch

🇬🇧 **English** · 🇩🇪 [Deutsch](06-cancel.de.md) · 🇹🇷 [Türkçe](06-cancel.tr.md)

The branch cancels an open order with a reason; the logged calls decide whether that is allowed ([US-12](../analysis/03-user-stories.md), [PD-09](../analysis/06-prototype-decisions.md), rule A5). Calls are logged with [API 05](05-ready-and-calls.md). Code: `OrderService.cancel`.

## 1. Endpoint
```http
POST /api/v1/orders/{id}/cancel
{"reason": "CUSTOMER_UNREACHABLE"}
```
Answer: the cancelled order (as in [API 03](03-orders.md)) or an error code.

## 2. Rules
| Reason | Allowed when | Store score |
|---|---|---|
| `BRANCH_OVERLOADED` | at once, no call needed | **counts** |
| `CUSTOMER_UNREACHABLE` | **2 unanswered calls at least 2 minutes apart** | does not count |
| `ITEM_MISSING` | 2 calls at least 2 minutes apart, **or** a call in which the customer agreed to cancel | counts |
| `WRONG_ADDRESS`, `CUSTOMER_CANCELLED` | never from the branch – only the channel sends them | – |

| Situation | Answer |
|---|---|
| reason not offered to the branch | 400 `REASON_NOT_ALLOWED` |
| order *Ready* or later | 409 `WRONG_STATUS` (rule A5: cancelling ends with *Ready*) |
| call rule not met | 422 `CALLS_NEEDED` with the number of logged calls |
| fine | 200; status `CANCELLED`, `cancelled_by = BRANCH`, history row with the reason, `ORDER_CANCELLED` in the audit log |

**Two locks on one door:** the service checks the rules and gives a clear message; the database trigger `orders_cancel_guard` (migration V2) checks them **again** and decides the store score itself. Even a wrong program cannot cancel without the calls or hide a cancellation that counts.

**Split orders (found while testing):** for the customer a split order is one order. Cancelling one part cancels **all open parts together**; if one part is already *Ready* or later, none can be cancelled → 409 `PART_NOT_OPEN`. The calls of all parts count together – the database trigger got the same rule in migration V6. Tried: part 2 of HT-10521 ready → cancelling part 1 refused; calls logged on part 2 of HT-10522 → *unreachable* on part 1 cancels both parts (history of part 2: *with part 1*). The panel shows *"This order is split into 2 parts. Cancelling cancels all parts together."* in the window, in server and in demo mode.

## 3. Tried on PostgreSQL
| Step | Answer |
|---|---|
| HT-10490 *wrong address* | 400 `REASON_NOT_ALLOWED` |
| HT-10490 *unreachable*, no calls | 422 – *0 logged* |
| 2 unanswered calls right after each other | 422 – *2 logged*, but not 2 minutes apart |
| first call moved 3 minutes back (test data) | 200 `CANCELLED`, store score **not** affected |
| HT-10492 *branch overloaded* | 200 `CANCELLED`, store score affected |
| HT-10483 (*Ready*) | 409 `WRONG_STATUS` |

## 4. In the panel
In server mode *Cancel* in the order window calls this API. A refusal appears in red in the panel's language (e.g. *"Customer unreachable" needs 2 unanswered calls at least 2 minutes apart.*); after success the order moves to the *Cancelled* tab with the reason and the store-score note. With this, **every step of the order window is saved on the server**: accept, calls, ready, cancel.

## 5. Tests
`OrderCancelTest` – 7 tests: split order cancelled together, refused when a part is ready, overloaded without calls, channel-only reasons, no cancel after *Ready*, *unreachable* (1 call, 2 calls 1 minute apart, one answered, 2 calls 2½ minutes apart), *item missing* with consent.
