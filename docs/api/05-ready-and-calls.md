# API 05 – Ready with amount protection, customer calls

🇬🇧 **English** · 🇩🇪 [Deutsch](05-ready-and-calls.de.md) · 🇹🇷 [Türkçe](05-ready-and-calls.tr.md)

The second part of the order API: the employee marks a picked order as *Ready* ([US-10](../analysis/03-user-stories.md)), the **amount protection** checks the result ([US-44, US-45, PD-06, PD-07](../analysis/06-prototype-decisions.md)) and every call to the customer is logged (US-35). Code: [`AmountProtection`](../../backend/src/main/java/com/vetispilot/order/AmountProtection.java), [`OrderService`](../../backend/src/main/java/com/vetispilot/order/OrderService.java).

## 1. Endpoints
| Method | Path | What it does |
|---|---|---|
| POST | `/api/v1/orders/{id}/calls` | log a call: `{"purpose": "MISSING_ITEM", "result": "REACHED", "answer": "AGREED_REMOVAL", "note": "…"}` |
| POST | `/api/v1/orders/{id}/ready` | `PICKING` → `READY`: `{"bags": 1, "lines": [{"sku": "PRD-001", "picked": 1, "weightKg": 1.04}, …], "customerOk": true}` |

`purpose`: MISSING_ITEM · WEIGHT · AMOUNT_DROP · CANCELLATION · `result`: REACHED · NO_ANSWER · `answer` only when REACHED. The order details ([API 03](03-orders.md)) now also show the calls and, per line, picked quantity, weight and final amount.

## 2. The checks, in this order
| # | Rule | Answer if broken |
|---|---|---|
| 1 | only an order in *Picking* can become ready | 409 `WRONG_STATUS` |
| 2 | every order line exactly once, never more than ordered | 400 `LINES_INCOMPLETE` / `UNKNOWN_LINE` / `DUPLICATE_LINE`, 422 `PICKED_MORE_THAN_ORDERED` |
| 3 | a weighed product needs its weight, within **±10 %** of the ordered weight | 422 `WEIGHT_MISSING` / `WEIGHT_OUT_OF_RANGE` |
| 4 | products total at most **+15 %** of the ordered value – a hard limit, even with the customer's yes | 422 `AMOUNT_TOO_HIGH` |
| 5 | a missing product or a drop of more than **15 %** needs at least **1 logged call** … | 422 `CALL_NEEDED` |
| 6 | … **and** the tick *customer informed and agreed* | 422 `CUSTOMER_APPROVAL_NEEDED` |

Then, in one transaction: lines saved as `PICKED` / `PARTIAL` / `REMOVED` (missing ones with the customer's decision `APPROVED` and 0 €), weighed lines charged by the weighed kg, `final_amount` = products + bags × bag fee of the branch, `customer_ok_at/by` when the approval was needed, history row and `ORDER_READY` in the audit log. Two employees at the same moment: only one wins, as with *start picking*.

**Why the order of the checks:** a wrong weight is a typing error and must be fixed first; only a correct total can be compared with the limits; the customer is asked only about real changes.

## 3. Tried on PostgreSQL – the banana example
HT-10482: 2 × milk 1.29 €, 1 croissant 2.49 €, 1 kg bananas 1.69 € (ordered 6.76 €).

| Step | Answer |
|---|---|
| bananas weighed **15 kg** | 422 `WEIGHT_OUT_OF_RANGE` – *allowed 0.90 – 1.10 kg* |
| croissants sold out, no call yet | 422 `CALL_NEEDED` – *total below 5.75 €* |
| call logged: reached, agreed to remove | 201 |
| ready without the tick | 422 `CUSTOMER_APPROVAL_NEEDED` |
| ready with the tick, bananas 1.04 kg, 1 bag | 200 `READY`, **4.59 €** = 2.58 + 1.76 (1.69 × 1.04) + 0.25 |

In the database: croissant `REMOVED`, decision `APPROVED`, 0.00 €; bananas `PICKED` 1.040 kg, 1.76 €; order approved by *Nadia Brenner*.

## 4. Tests
- `AmountProtectionTest` – 7 tests with the numbers of the docs table (7.00 € → max 8.05 €, approval below 5.95 €), 15 kg bananas, weighed price, missing weight, missing product, drop limit, +15 % edge.
- `OrderReadyTest` – 9 tests: status, lines, weight, call and tick rule, what is saved, call rules.

## 5. The panel uses this API
In server mode the order window calls this API. *Call customer* first asks for the result (*Reached, agreed* / *No answer*) and logs it; *Ready* checks the same rules at once in the browser and then sends the picked lines, weights, bags and the tick to the server. A refusal of the server is shown in red in the window. Tried with HT-10483 (coffee picked, 1 of 2 milks): blocked without a call → call *reached* → tick → *Ready* 7.43 € = 5.99 + 1.19 + 0.25; database: milk `PARTIAL` `APPROVED`, approved by Lukas Hartmann, call `MISSING_ITEM REACHED AGREED_REMOVAL`. Cancellation: [API 06](06-cancel.md); split orders: [API 04 §5](04-channel-orders.md).
