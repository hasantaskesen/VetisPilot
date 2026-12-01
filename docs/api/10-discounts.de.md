# API 10 – Zeitlich begrenzte Rabatte pro Kanal

🇬🇧 [English](10-discounts.md) · 🇩🇪 **Deutsch** · 🇹🇷 [Türkçe](10-discounts.tr.md)

Eine Filiale setzt Produkte in **einem Kanal** für eine bestimmte Zeit im Preis herab, damit Produkte kurz vor dem Mindesthaltbarkeitsdatum verkauft statt weggeworfen werden ([US-54](../analysis/03-user-stories.de.md), [PD-18](../analysis/06-prototype-decisions.de.md)). Code: [`backend/src/main/java/com/vetispilot/discount`](../../backend/src/main/java/com/vetispilot/discount).

## 1. Endpunkte
| Methode und Pfad | Was passiert |
|---|---|
| `GET /api/v1/discounts?channel=HTGO` | laufende Rabatte zuerst (die bald endenden vorne), dann die 10 zuletzt beendeten |
| `POST /api/v1/discounts` | Rabatt starten → 201 mit dem Rabatt und `skipped` (Produkte, die schon in einem anderen sind) |
| `POST /api/v1/discounts/{id}/stop` | laufenden Rabatt beenden |

Alle brauchen eine Anmeldung; die Filiale kommt aus dem Token. Start:
```json
{"channel": "HTGO", "scope": "BEST_BEFORE", "type": "PERCENT", "value": 30, "minutes": 120}
```
| Feld | Werte |
|---|---|
| `scope` | `ALL` · `CATEGORY` (+ `category`, z. B. `SWT`) · `PRODUCTS` (+ `skus`) · `BEST_BEFORE` (MHD in 0 – 3 Tagen; `skus` = nur die abgehakten) |
| `type` · `value` | `PERCENT` (mehr als 0, höchstens 70) oder `AMOUNT` (Euro Nachlass) |
| `minutes` | 1 Minute bis 12 Wochen |

## 2. Regeln
| Regel | Wo geprüft | Antwort |
|---|---|---|
| höchstens 70 % | Backend **und** CHECK in der Datenbank | 400 `INVALID_VALUE` |
| ein Preis nie unter 0,01 € und nie mehr als 70 % Nachlass (auch bei Euro-Betrag) | Preisberechnung | – |
| **ein laufender Rabatt pro Produkt und Kanal**: ein Produkt, das schon in einem ist, bleibt draußen und steht in `skipped` | Backend (mit Sperre pro Filiale und Kanal) **und** Trigger V8 | 409 `ALL_IN_DISCOUNT`, wenn keins übrig bleibt |
| nur Produkte mit Bestand; MHD überschritten = wird nicht verkauft | Backend | 422 `NO_PRODUCTS` |
| die Produkte werden beim Start **festgelegt** | – | – |
| eine neue Bestellung speichert den Rabattpreis und den Rabatt (`order_items.discount_id`, US-14); Beenden ändert nie aufgegebene Bestellungen | Bestelleingang | – |
| beenden nur, solange er läuft | Backend | 409 `NOT_RUNNING` · 404 |

Jeder Start und jedes Beenden steht im Audit-Log (`DISCOUNT_STARTED`, `DISCOUNT_STOPPED`).

## 3. Mit PostgreSQL ausprobiert
MHD −30 % für 2 Std. → 201, 4 Produkte · *alle Produkte* −10 % → 201, die 4 stehen in `skipped` · MHD noch einmal → 409 · 75 % → 400 · GK Kategorie Süßes −0,50 € → 201 · Bestellung HT-10527: Vollmilch 1,29 € → **0,90 €**, Cola 1,89 € → **1,70 €**, jede Zeile mit ihrem Rabatt · beenden → 200, noch einmal → 409, unbekannt → 404 · ohne Anmeldung → 401 · ein belegtes Produkt direkt per SQL einfügen → `DISCOUNT_OVERLAP` vom Trigger.

## 4. Tests
`DiscountServiceTest` – 7 Tests: mehr als 70 % abgelehnt, Dauer, belegte Produkte bleiben draußen, alle belegt, keine Produkte, beendeten Rabatt beenden, Preisregeln (1,29 € − 30 % = 0,90 €, höchstens 70 % Nachlass, nie unter 0,01 €).

## 5. Im Panel
Im Server-Modus nutzt der Bildschirm *Rabatte* diese API: Laufende und beendete Rabatte kommen vom Server, *Rabatt starten* und *Beenden* werden dort gespeichert, und die Preisschilder in der Produktliste folgen ihnen. Im Demo-Modus behält der Bildschirm seine Beispielrabatte.
