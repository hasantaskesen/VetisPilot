# API 10 – Time-limited discounts per channel

🇬🇧 **English** · 🇩🇪 [Deutsch](10-discounts.de.md) · 🇹🇷 [Türkçe](10-discounts.tr.md)

A branch puts products on sale in **one channel** for a set time, so products close to their best-before date are sold instead of thrown away ([US-54](../analysis/03-user-stories.md), [PD-18](../analysis/06-prototype-decisions.md)). Code: [`backend/src/main/java/com/vetispilot/discount`](../../backend/src/main/java/com/vetispilot/discount).

## 1. Endpoints
| Method and path | What it does |
|---|---|
| `GET /api/v1/discounts?channel=HTGO` | running discounts first (ending soonest first), then the 10 that ended last |
| `POST /api/v1/discounts` | start a discount → 201 with the discount and `skipped` (products already in another one) |
| `POST /api/v1/discounts/{id}/stop` | stop a running discount |

All need a login; the branch comes from the token. Start:
```json
{"channel": "HTGO", "scope": "BEST_BEFORE", "type": "PERCENT", "value": 30, "minutes": 120}
```
| Field | Values |
|---|---|
| `scope` | `ALL` · `CATEGORY` (+ `category`, e.g. `SWT`) · `PRODUCTS` (+ `skus`) · `BEST_BEFORE` (best-before date 0 – 3 days away; `skus` = only the ticked ones) |
| `type` · `value` | `PERCENT` (more than 0, at most 70) or `AMOUNT` (euros off) |
| `minutes` | 1 minute to 12 weeks |

## 2. Rules
| Rule | Where it is checked | Answer |
|---|---|---|
| at most 70 % | backend **and** CHECK in the database | 400 `INVALID_VALUE` |
| a price never below €0.01 and never more than 70 % off (also with a euro amount) | price calculation | – |
| **one running discount per product and channel**: a product already in one is left out and listed in `skipped` | backend (with a lock per branch and channel) **and** trigger V8 | 409 `ALL_IN_DISCOUNT` when nothing is left |
| only products in stock; past their best-before date = not sold | backend | 422 `NO_PRODUCTS` |
| the products are **fixed** when the discount starts | – | – |
| a new order stores the discounted price and the discount (`order_items.discount_id`, US-14); stopping never changes placed orders | order intake | – |
| stopping only while it runs | backend | 409 `NOT_RUNNING` · 404 |

Every start and stop is in the audit log (`DISCOUNT_STARTED`, `DISCOUNT_STOPPED`).

## 3. Tried with PostgreSQL
Best-before −30 % for 2 h → 201, 4 products · *all products* −10 % → 201, the 4 listed in `skipped` · best-before again → 409 · 75 % → 400 · GK category sweets −€0.50 → 201 · order HT-10527: whole milk €1.29 → **€0.90**, cola €1.89 → **€1.70**, each line with its discount · stop → 200, again → 409, unknown → 404 · without login → 401 · inserting a busy product directly in SQL → `DISCOUNT_OVERLAP` from the trigger.

## 4. Tests
`DiscountServiceTest` – 7 tests: more than 70 % refused, duration, busy products left out, all busy, no products, stopping an ended discount, price rules (€1.29 − 30 % = €0.90, at most 70 % off, never below €0.01).

## 5. In the panel
In server mode the *Discounts* screen uses this API: the running and ended discounts come from the server, *Start discount* and *Stop* are saved there, and the price tags in the product list follow them. In demo mode the screen keeps its sample discounts.
