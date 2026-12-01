# API 02 – Products and sale status

🇬🇧 **English** · 🇩🇪 [Deutsch](02-products.de.md) · 🇹🇷 [Türkçe](02-products.tr.md)

The product list of the logged-in employee's branch and the switch that opens or closes a product for sale in one channel ([US-40, PD-02](../analysis/06-prototype-decisions.md)). Screens: product list and sale status ([05 – Screens](../analysis/05-screens.md)). Code: [`backend/src/main/java/com/vetispilot/product`](../../backend/src/main/java/com/vetispilot/product). Login: [API 01](01-login.md).

## 1. Endpoints
| Method | Path | What it does |
|---|---|---|
| GET | `/api/v1/products` | all active products of the branch, sorted by category |
| GET | `/api/v1/products?q=milch` | search in the names (EN, DE, TR), brand, SKU and barcode – not case-sensitive |
| GET | `/api/v1/products?category=DRY` | only one category |
| PATCH | `/api/v1/products/{sku}/sale` | body `{"channel": "GK", "onSale": false}` – close or open the sale in one channel |

All endpoints need the login token. The **branch always comes from the token**, never from the request, so nobody can read or change another branch.

**One product in the answer**
```json
{"sku": "FRZ-004", "barcode": "2000000000794", "brand": "Frostvale", "category": "FRZ",
 "name": {"en": "Frozen Pizza Margherita", "de": "Tiefkühlpizza Margherita", "tr": "Dondurulmuş Margarita Pizza"},
 "size": {"en": "350 g", "de": "350 g", "tr": "350 g"},
 "price": 2.79, "soldBy": "PIECE", "weightKg": null, "volumeL": 1.20,
 "stock": 46, "bestBefore": "2027-01-08", "daysLeft": 40,
 "onSale": {"HTGO": true, "GK": false}}
```
The answer carries all three languages; the panel shows the user's language.

## 2. Rules
| Rule | Answer |
|---|---|
| A product is **on sale** in a channel when it is in stock **and** the branch did not close it there | `onSale` per channel |
| A product without stock cannot be opened | 409 `OUT_OF_STOCK` |
| Unknown channel / unknown SKU | 404 `UNKNOWN_CHANNEL` / `UNKNOWN_PRODUCT` |
| Account without a branch (seller, admin) | 403 `NO_BRANCH` – choosing a branch comes with US-21 |
| No token | 401 |
| Every open / close | row in `audit_log` (`PRODUCT_SALE_OPENED` / `PRODUCT_SALE_CLOSED`, with channel and branch) |

`daysLeft` counts the days until the best-before date in Berlin time; the discount page (PD-18) uses it for *best-before soon*.

## 3. Lesson learned: the Turkish "I"
The search first lower-cased the text in Java. On a computer set to Turkish, Java turns `MILCH` into `mılch` (dotless ı), so the German search found nothing. Now the database lower-cases both sides, and codes like `gk` are upper-cased with `Locale.ROOT`. Tried with `MILCH`, `SÜT`, `DİŞ`, barcode and SKU.

## 4. Demo data
[`db/demo/V4__demo_products.sql`](../../backend/src/main/resources/db/demo/V4__demo_products.sql) loads the 12 categories, 12 fictional brands and the 16 products of the prototype with stock, volume, best-before date (counted from the day the data is loaded) and the products closed in a channel (pizza in GK, toothpaste in both, chips in HTGO).

## 5. Tests
- `ProductServiceTest` – 7 tests: on sale / closed / no stock, `daysLeft`, out-of-stock refusal, unknown channel and product, audit row.
- `ProductControllerTest` – 6 tests: login needed, branch from the token, 403 without a branch, 409, 400.
- Tried by hand on PostgreSQL: list (16 products), search, category filter, close and open cola in GK, audit rows.

## 6. The panel uses this API
In server mode ([API 01 §6](01-login.md)) the panel loads `GET /products` right after the login and again each time the *Product list* or *Sale open / close* screen is opened. The rows are copied into the panel's own product table, so orders, discounts and reports keep working with the real prices, stock, volumes and best-before dates. A green label *from the database* next to the title shows it.

A sale switch sends `PATCH /products/{sku}/sale` and changes on the screen **only after the server said yes**; if the server cannot be reached, the switch stays as it was and a message says the change was not saved. An expired token logs the user out. In demo mode (GitHub Pages) the switches work only in the browser, as before.

Tried in the browser: close cola in GK → row in `product_channel_status` (*updated by Nadia Brenner*) and `PRODUCT_SALE_CLOSED` in the audit log → still closed after reloading the page → opened again.

## Never sold after the best-before date
A product whose best-before date in the branch lies **before today** (Berlin date; the day itself still counts) is never sold: the list shows `onSale: false` in every channel, opening the sale answers 409 `PRODUCT_EXPIRED`, a signed channel order with it is refused as a whole with 422 `PRODUCT_EXPIRED`, discounts leave it out, and the database refuses such an order line too (trigger V11). The panel shows it with a red *Past best-before – not sold* tag and a locked switch. Tests: `ChannelOrderServiceTest`, `ApiFlowIntegrationTest.aProductPastItsBestBeforeDateIsNeverSold`.
