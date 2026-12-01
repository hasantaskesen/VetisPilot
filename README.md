# VetisPilot

🇬🇧 **English** · 🇩🇪 [Deutsch](README.de.md) · 🇹🇷 [Türkçe](README.tr.md)

[![CI](https://github.com/hasantaskesen/VetisPilot/actions/workflows/ci.yml/badge.svg)](https://github.com/hasantaskesen/VetisPilot/actions/workflows/ci.yml)

**Multi-Channel Orders** – one seller panel for orders coming from two delivery channels.

A supermarket branch receives orders from two (fictional) delivery platforms, **HTGO Market** and **GK Market**, and handles all of them in one panel: accept and pick orders, call the customer, split big orders between couriers, take back returns with a QR code, run discounts and read the sales report – in **English, German and Turkish**.

> ✅ **Version 1.0 – finished on 3 December 2026.** From the analysis to a tested REST API with a real database, automatic tests on every push and a one-command start. Built as a portfolio project for a business informatics (*Wirtschaftsinformatik*) internship.

| Home | Sales report |
|---|---|
| ![Home page: active orders, pending returns, ratings and today's numbers per channel](assets/screenshots/01-home.jpg) | ![Weekly sales report from the database](assets/screenshots/02-report-week.jpg) |
| **Discounts** | **Reviews** |
| ![Discount for products close to their best-before date](assets/screenshots/03-discounts.jpg) | ![Ratings with star distribution and criteria](assets/screenshots/04-reviews.jpg) |

**▶️ Live demo:** [open the panel](https://hasantaskesen.github.io/VetisPilot/prototype/panel.html) – log in with `nadia.brenner@lindenkorb.example` / `Nadia#2026` (sample data in the browser, nothing is saved).

## Run it on your computer – one command
Needs only [Docker Desktop](https://www.docker.com/products/docker-desktop/).
```powershell
git clone https://github.com/hasantaskesen/VetisPilot.git
cd VetisPilot
copy .env.example .env        # then put your own secrets into .env
docker compose up -d --build
```
Open **http://localhost:8767/panel.html** and log in with `nadia.brenner@lindenkorb.example` / `Nadia#2026`. The panel now works on the real database (🟢 *connected to the server*).

| Container | What | Address |
|---|---|---|
| `vetispilot-db` | PostgreSQL 16 | `localhost:5432` |
| `vetispilot-backend` | Spring Boot API (Java 21); Flyway creates the tables and the demo data | `http://localhost:8080/api/v1` |
| `vetispilot-panel` | the panel (nginx) | `http://localhost:8767/panel.html` |

Stop: `docker compose down` · start again from an empty database: `docker compose down -v`. Send a channel order like a delivery platform would: `java tools/SendChannelOrder.java HTGO next 2 DRY-001:2` ([details](docs/api/04-channel-orders.md)).

## What it does
| Area | In version 1.0 |
|---|---|
| **Orders from two channels** | signed with HMAC-SHA256, each order stored once (idempotent), new-order banner and sound per channel, waiting time with *late* / *very late* |
| **Picking** | accept → pick → *ready*; amount protection (weight ±10 %, total at most +15 %, missing items only after a logged call and the customer's OK) |
| **Split orders** | an order over 20 litres is split between 2, 3, 4 … couriers by volume; the parts are cancelled together |
| **Cancellation** | reasons with rules (e.g. *customer unreachable* only after two calls 2 minutes apart); the channel reports *on the way*, *delivered* or its own cancellation |
| **Returns** | request from the channel → approve / reject → courier back at the store → one-time **QR code** → refund; partial returns |
| **Products** | stock, best-before date, on sale per channel; **never sold after the best-before date** |
| **Discounts** | per channel and time: all, a category, chosen products or *best-before soon*; at most 70 %, one discount per product; new orders keep the discounted price |
| **Reports** | day, week, month, year in Berlin time; revenue, average basket, cancellations, returns, best sellers |
| **Reviews** | average, star distribution, service / taste / delivery |
| **Everything** | three languages, day and night mode, works on a phone |

## How it is built
```mermaid
flowchart LR
    CH["Delivery channels<br/>HTGO · GK<br/>(simulated: tools/SendChannelOrder)"] -- "signed JSON<br/>HMAC-SHA256" --> API
    P["Panel<br/>HTML · CSS · JavaScript<br/>EN / DE / TR"] -- "REST + JWT" --> API
    C["Courier<br/>(scans the QR code)"] -- "one-time code" --> API
    API["Spring Boot API<br/>Java 21 · 29 endpoints"] -- "SQL (JdbcTemplate)" --> DB[("PostgreSQL 16<br/>Flyway V1 – V11<br/>triggers = 2nd lock")]
```

| Layer | Technology |
|---|---|
| Backend | Java 21, Spring Boot 3.5, Spring Security, plain SQL with `JdbcTemplate` |
| Database | PostgreSQL 16, Flyway migrations, triggers and CHECK constraints |
| Panel | one HTML file with CSS and JavaScript, no framework; sample data without a server |
| Tests | JUnit 5, Mockito, Testcontainers (real PostgreSQL), GitHub Actions |
| Run | Docker Compose: database, API, nginx |

**Rules are checked twice:** the backend refuses a wrong request with a clear error code, and the database refuses it again with a trigger or constraint – even if someone writes SQL directly ("second lock").

## Quality
- **126 tests** – 118 unit tests and 8 end-to-end tests over HTTP against a real PostgreSQL in Docker ([details](docs/api/12-tests-and-ci.md))
- **CI:** every push to GitHub builds the project and runs all tests (badge at the top)
- every endpoint documented in three languages and tried by hand on the real database

## Security
| Topic | How |
|---|---|
| Passwords | BCrypt; the account is locked for 15 minutes after 5 wrong passwords |
| Login | JWT, valid for 8 hours; the branch always comes from the token, never from the request |
| Channels | HMAC-SHA256 signature over time + body, 5-minute window against replays, constant-time compare |
| QR codes | random, shown once; only the SHA-256 is stored; a code works once |
| Secrets | only in `.env` (never in Git); `.env.example` shows the names |
| Traceability | audit log for logins, status changes, calls, returns and discounts |
| Network | Docker ports only on `127.0.0.1`; CORS only for the panel |
| Privacy | reviews show only first name + initial; WhatsApp numbers are masked (GDPR) |

## Documentation
- [01 – Scope](docs/analysis/01-scope.md)
- [02 – Roles and Permissions](docs/analysis/02-roles-permissions.md)
- [03 – User Stories](docs/analysis/03-user-stories.md)
- [04 – Order Process](docs/analysis/04-order-process.md)
- [05 – Screen List](docs/analysis/05-screens.md)
- [06 – Decisions from the clickable prototype](docs/analysis/06-prototype-decisions.md)
- [Database – Data Model (ER)](docs/database/01-er-model.md)
- [API 01 – Login](docs/api/01-login.md)
- [API 02 – Products and sale status](docs/api/02-products.md)
- [API 03 – Orders (list, details, start picking)](docs/api/03-orders.md)
- [API 04 – Signed orders from a channel](docs/api/04-channel-orders.md)
- [API 05 – Ready with amount protection, customer calls](docs/api/05-ready-and-calls.md)
- [API 06 – Cancellation by the branch](docs/api/06-cancel.md)
- [API 07 – Status messages from the channel](docs/api/07-channel-status.md)
- [API 08 – Returns, QR handover and refund](docs/api/08-returns.md)
- [API 09 – Sales report and home page numbers](docs/api/09-reports.md)
- [API 10 – Time-limited discounts per channel](docs/api/10-discounts.md)
- [API 11 – Customer ratings](docs/api/11-reviews.md)
- [12 – Tests and continuous integration](docs/api/12-tests-and-ci.md)
- [The panel](prototype/panel.html) (v1.0.1) – one HTML file in three languages; with sample data in the browser, with the real database when the backend runs

## Colour language of the panel
Colours always mean the same thing, so a branch employee understands a list at a glance – in day and in night mode.

| Colour | Meaning | Example |
|---|---|---|
| 🔵 Blue / 🟤 brown | The channel: **HTGO Market** / **GK Market** (headers, alerts, reports) | New-order banner in the channel's colour |
| 🟢 Green | Good / can go on now | Active orders, product on sale, *courier is at the store to pick up the order*, return received |
| 🟣 Purple | Courier is moving | *Courier on the way to the store*, *courier on the way to the delivery address* |
| 🟠 Orange | Needs attention soon | Order *late* (6+ min), *courier is bringing a return back to the store* |
| 🔴 Red | Act now / blocked | Order *very late* (12+ min), pending returns, amount limit exceeded, cancellation |
| ⚪ Grey | Not possible yet | *Cancel* before a reason is chosen, switch off |

## Next version
Designed and clickable in the panel, but not yet on the server:
- **WhatsApp reminders** for late orders to the staff on shift (with consent, works council)
- **User and branch management** – admin panel for sellers, branches and roles
- a **React** version of the panel and product photos uploaded by the seller
- real channel connections instead of the simulator

---
*HTGO Market, GK Market and Lindenkorb are fictional brands created for this project. All people and data are invented.*
