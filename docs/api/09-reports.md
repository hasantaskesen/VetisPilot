# API 09 – Sales report and home page numbers

🇬🇧 **English** · 🇩🇪 [Deutsch](09-reports.de.md) · 🇹🇷 [Türkçe](09-reports.tr.md)

The numbers of the home page and the sales report per day, week, month and year ([US-52](../analysis/03-user-stories.md), [PD-15](../analysis/06-prototype-decisions.md)), counted from the real orders of the branch. Code: [`backend/src/main/java/com/vetispilot/report`](../../backend/src/main/java/com/vetispilot/report).

## 1. Endpoints
| Method and path | What it does |
|---|---|
| `GET /api/v1/reports?channel=HTGO&period=DAY` | report of one channel; `period` = `DAY` (default) · `WEEK` · `MONTH` · `YEAR` |
| `GET /api/v1/reports/home` | per channel: open orders, returns waiting for a decision and today's numbers |

Both need a login; the branch always comes from the token.

## 2. Periods and bars
| Period | From – to | One bar = |
|---|---|---|
| `DAY` | today | one opening hour 08 – 21 (earlier / later orders join the first / last hour) |
| `WEEK` | the last 7 days, today included | one day |
| `MONTH` | the 1st of the month – today | one day |
| `YEAR` | 1 January – today | one month |

Days and hours follow **Berlin time**, also when the server runs in another time zone.

## 3. What each number means
| Number | Definition |
|---|---|
| `orders` | customer orders received in the period; a **split order counts once** |
| `cancelled` | of these, the cancelled ones |
| `revenue` | orders that were not cancelled: the **final amount** once ready, before that the ordered amount |
| `returns` | return requests in the period |
| `refunds` · `netRevenue` | money refunded in the period · revenue − refunds |
| `avgBasket` | revenue ÷ (orders − cancelled); 0 when nothing is left |
| `topProducts` | the 5 products sold most (quantity) in orders that were not cancelled |

Example answer (shortened):
```json
{"channel":"HTGO","period":"WEEK","from":"2026-11-25","to":"2026-12-01",
 "totals":{"orders":19,"revenue":102.72,"cancelled":10,"returns":3,"refunds":2.97,"netRevenue":99.75,"avgBasket":11.41},
 "buckets":[{"key":"2026-11-29","orders":18,"revenue":102.72,"cancelled":9,"returns":0}, …],
 "topProducts":[{"sku":"DRY-001","name":{"en":"Whole Milk 3.5%", …},"brand":"Milvara","quantity":14}, …]}
```
Unknown period → 400 `UNKNOWN_PERIOD` · without login → 401.

## 4. Tests
`ReportServiceTest` – 3 tests: average basket without the cancelled orders, no division by zero, unknown period refused. Tried with PostgreSQL: day, week and year of HTGO, the home numbers of both channels, 400 and 401.

## 5. In the panel
In server mode the home page (*Daily* boxes) and the sales report use this API: bars, table, the five boxes and the best sellers come from the database; the panel asks again at most every 4 seconds while the screen is open. In demo mode the report keeps its sample numbers.
