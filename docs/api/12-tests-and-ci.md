# 12 – Tests and continuous integration

🇬🇧 **English** · 🇩🇪 [Deutsch](12-tests-and-ci.de.md) · 🇹🇷 [Türkçe](12-tests-and-ci.tr.md)

## 1. Two kinds of tests
| Kind | How many | What runs | Speed |
|---|---|---|---|
| **Unit tests** | 118 | one class at a time; the database is replaced by a mock (Mockito) | a few seconds |
| **Integration tests** | 8 | the **whole application** over HTTP against a real **PostgreSQL 16** in a throw-away Docker container (Testcontainers); Flyway runs every migration V1 – V11 with the demo data | about 40 s |

The integration tests check what a mock cannot: the SQL itself, the database triggers and constraints (the "second lock"), and the flows across several endpoints.

| Test | Flow |
|---|---|
| migrations | every migration ran, demo data and both channels are there |
| login | wrong password → 401, no token → 401, with token → 200 |
| signed order + discount | −30 % on whole milk → second discount on it refused → wrong signature 401 → order 201 → sent again 200 `duplicate` → line stores **€0.90** and the discount → stopping keeps the price |
| split order | 8 × 5.2 L water → **3 parts** → cancelling part 1 cancels all three |
| return | request → QR refused before approval → approve → courier on the way / at the store → one-time code (only its SHA-256 is stored) → scanned → refunded → second scan 404 |
| reports and reviews | HTGO 4.8 from 8 reviews; average basket = revenue ÷ (orders − cancelled); unknown period 400 |
| best-before | a product past its best-before date: not on sale, cannot be opened, left out of discounts, order refused with 422, order line refused by the trigger |
| database rules | 80 % discount refused by the CHECK; "customer unreachable" without two calls refused by the trigger – both straight in SQL, without the backend |

Code: [`backend/src/test/java/com/vetispilot/it`](../../backend/src/test/java/com/vetispilot/it). The tests bring their own test-only keys; no `.env` is needed. Without Docker they are skipped, not failed.

## 2. Run them
```powershell
cd backend
./mvnw verify
```
Docker Desktop must be running for the integration tests. Docker Engine 29 refuses old API versions, so [`docker-java.properties`](../../backend/src/test/resources/docker-java.properties) asks with API 1.44.

## 3. Continuous integration (GitHub Actions)
[`.github/workflows/ci.yml`](../../.github/workflows/ci.yml) runs `./mvnw -B verify` on every push to `main` and on every pull request: Java 21, Maven cache, all 126 tests including the real database. The test reports are kept for 7 days. The badge at the top of the README shows the result of the last run.
