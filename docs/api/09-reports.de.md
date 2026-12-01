# API 09 – Verkaufsbericht und Zahlen der Startseite

🇬🇧 [English](09-reports.md) · 🇩🇪 **Deutsch** · 🇹🇷 [Türkçe](09-reports.tr.md)

Die Zahlen der Startseite und der Verkaufsbericht pro Tag, Woche, Monat und Jahr ([US-52](../analysis/03-user-stories.de.md), [PD-15](../analysis/06-prototype-decisions.de.md)), gezählt aus den echten Bestellungen der Filiale. Code: [`backend/src/main/java/com/vetispilot/report`](../../backend/src/main/java/com/vetispilot/report).

## 1. Endpunkte
| Methode und Pfad | Was passiert |
|---|---|
| `GET /api/v1/reports?channel=HTGO&period=DAY` | Bericht eines Kanals; `period` = `DAY` (Standard) · `WEEK` · `MONTH` · `YEAR` |
| `GET /api/v1/reports/home` | pro Kanal: offene Bestellungen, Retouren ohne Entscheidung und die Zahlen von heute |

Beide brauchen eine Anmeldung; die Filiale kommt immer aus dem Token.

## 2. Zeiträume und Balken
| Zeitraum | Von – bis | Ein Balken = |
|---|---|---|
| `DAY` | heute | eine Öffnungsstunde 08 – 21 (frühere / spätere Bestellungen zählen zur ersten / letzten Stunde) |
| `WEEK` | die letzten 7 Tage inklusive heute | ein Tag |
| `MONTH` | der 1. des Monats – heute | ein Tag |
| `YEAR` | 1. Januar – heute | ein Monat |

Tage und Stunden folgen der **Berliner Zeit**, auch wenn der Server in einer anderen Zeitzone läuft.

## 3. Was jede Zahl bedeutet
| Zahl | Definition |
|---|---|
| `orders` | Kundenbestellungen im Zeitraum; eine **geteilte Bestellung zählt einmal** |
| `cancelled` | davon die stornierten |
| `revenue` | nicht stornierte Bestellungen: der **Endbetrag**, sobald fertig, vorher der bestellte Betrag |
| `returns` | Retourenanfragen im Zeitraum |
| `refunds` · `netRevenue` | im Zeitraum erstattetes Geld · Umsatz − Erstattungen |
| `avgBasket` | Umsatz ÷ (Bestellungen − Stornos); 0, wenn keine übrig sind |
| `topProducts` | die 5 meistverkauften Produkte (Menge) in nicht stornierten Bestellungen |

Beispielantwort (gekürzt):
```json
{"channel":"HTGO","period":"WEEK","from":"2026-11-25","to":"2026-12-01",
 "totals":{"orders":19,"revenue":102.72,"cancelled":10,"returns":3,"refunds":2.97,"netRevenue":99.75,"avgBasket":11.41},
 "buckets":[{"key":"2026-11-29","orders":18,"revenue":102.72,"cancelled":9,"returns":0}, …],
 "topProducts":[{"sku":"DRY-001","name":{"de":"Vollmilch 3,5 %", …},"brand":"Milvara","quantity":14}, …]}
```
Unbekannter Zeitraum → 400 `UNKNOWN_PERIOD` · ohne Anmeldung → 401.

## 4. Tests
`ReportServiceTest` – 3 Tests: Durchschnittskorb ohne stornierte Bestellungen, keine Division durch null, unbekannter Zeitraum abgelehnt. Mit PostgreSQL ausprobiert: Tag, Woche und Jahr von HTGO, die Startseitenzahlen beider Kanäle, 400 und 401.

## 5. Im Panel
Im Server-Modus nutzen die Startseite (Kästen *Täglich*) und der Verkaufsbericht diese API: Balken, Tabelle, die fünf Kästen und die Bestseller kommen aus der Datenbank; solange der Bildschirm offen ist, fragt das Panel höchstens alle 4 Sekunden neu. Im Demo-Modus behält der Bericht seine Beispielzahlen.
