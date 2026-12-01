# API 11 – Customer ratings

🇬🇧 **English** · 🇩🇪 [Deutsch](11-reviews.de.md) · 🇹🇷 [Türkçe](11-reviews.tr.md)

Customers rate in the channel app after delivery: 1 – 5 stars for **service, taste and delivery**. The panel only reads them ([US-51](../analysis/03-user-stories.md)). Code: [`backend/src/main/java/com/vetispilot/review`](../../backend/src/main/java/com/vetispilot/review).

## 1. Endpoint
| Method and path | What it does |
|---|---|
| `GET /api/v1/reviews?channel=HTGO` | average, star distribution, the three criteria and the latest 20 reviews of the branch |

Needs a login; the branch comes from the token. Unknown channel → 404 · without login → 401.

```json
{"channel":"GK","count":7,"average":4.4,"distribution":[4,2,1,0,0],
 "criteria":{"service":4.4,"taste":4.6,"delivery":4.1},
 "latest":[{"orderNo":"GK-55110","customerName":"Mia H.","service":3,"taste":4,"delivery":2,"overall":3.0,
            "comment":"Delivery took almost an hour.","createdAt":"2026-11-29T19:49:50Z"}, …]}
```

## 2. Calculation
| Number | Definition |
|---|---|
| `overall` of one review | average of its three criteria, one decimal (5, 5, 4 → 4.7) |
| `average` | average of the overall stars of all reviews |
| `distribution` | number of reviews with 5, 4, 3, 2, 1 stars – each counted under its **rounded** overall stars |
| `criteria` | average per criterion |

Privacy: only the first name and the initial come from the channel (`customer_name`, migration V9). The text stays in the language the customer wrote it in.

## 3. Demo data and tests
[`V10__demo_reviews.sql`](../../backend/src/main/resources/db/demo/V10__demo_reviews.sql) adds 14 delivered orders of the last three weeks (the reports show them too) and 15 reviews in German, English and Turkish. `ReviewServiceTest` checks the overall stars; tried with PostgreSQL: HTGO 4.8 from 8 reviews, GK 4.4 from 7, 404 and 401.

## 4. In the panel
In server mode the stars on the home page and the *Reviews* screen use this API; a review without text shows only the stars. In demo mode the panel keeps its sample ratings.
