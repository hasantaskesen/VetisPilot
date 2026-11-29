# API 06 – Stornierung durch die Filiale

🇬🇧 [English](06-cancel.md) · 🇩🇪 **Deutsch** · 🇹🇷 [Türkçe](06-cancel.tr.md)

Die Filiale storniert eine offene Bestellung mit einem Grund; die protokollierten Anrufe entscheiden, ob das erlaubt ist ([US-12](../analysis/03-user-stories.de.md), [PD-09](../analysis/06-prototype-decisions.de.md), Regel A5). Anrufe werden mit [API 05](05-ready-and-calls.de.md) protokolliert. Code: `OrderService.cancel`.

## 1. Endpunkt
```http
POST /api/v1/orders/{id}/cancel
{"reason": "CUSTOMER_UNREACHABLE"}
```
Antwort: die stornierte Bestellung (wie in [API 03](03-orders.de.md)) oder ein Fehlercode.

## 2. Regeln
| Grund | Erlaubt, wenn | Filialbewertung |
|---|---|---|
| `BRANCH_OVERLOADED` | sofort, kein Anruf nötig | **zählt** |
| `CUSTOMER_UNREACHABLE` | **2 unbeantwortete Anrufe im Abstand von mindestens 2 Minuten** | zählt nicht |
| `ITEM_MISSING` | 2 Anrufe im Abstand von mindestens 2 Minuten **oder** ein Anruf, in dem der Kunde der Stornierung zustimmte | zählt |
| `WRONG_ADDRESS`, `CUSTOMER_CANCELLED` | nie von der Filiale – nur der Kanal sendet sie | – |

| Situation | Antwort |
|---|---|
| Grund wird der Filiale nicht angeboten | 400 `REASON_NOT_ALLOWED` |
| Bestellung *Fertig* oder später | 409 `WRONG_STATUS` (Regel A5: Stornieren endet mit *Fertig*) |
| Anrufregel nicht erfüllt | 422 `CALLS_NEEDED` mit der Zahl der protokollierten Anrufe |
| in Ordnung | 200; Status `CANCELLED`, `cancelled_by = BRANCH`, Verlaufszeile mit dem Grund, `ORDER_CANCELLED` im Audit-Log |

**Zwei Schlösser an einer Tür:** Der Service prüft die Regeln und gibt eine klare Meldung; der Datenbank-Trigger `orders_cancel_guard` (Migration V2) prüft sie **noch einmal** und entscheidet selbst über die Filialbewertung. Selbst ein fehlerhaftes Programm kann ohne die Anrufe nicht stornieren oder eine zählende Stornierung verstecken.

**Geteilte Bestellungen (beim Testen gefunden):** Für den Kunden ist eine geteilte Bestellung eine Bestellung. Wird ein Teil storniert, werden **alle offenen Teile zusammen** storniert; ist ein Teil schon *Fertig* oder weiter, kann keiner storniert werden → 409 `PART_NOT_OPEN`. Die Anrufe aller Teile zählen zusammen – der Datenbank-Trigger hat dieselbe Regel mit Migration V6 bekommen. Ausprobiert: Teil 2 von HT-10521 fertig → Stornieren von Teil 1 abgelehnt; Anrufe bei Teil 2 von HT-10522 → *nicht erreichbar* bei Teil 1 storniert beide Teile (Verlauf von Teil 2: *mit Teil 1*). Das Panel zeigt im Fenster *„Diese Bestellung ist in 2 Teile geteilt. Beim Stornieren werden alle Teile zusammen storniert.“*, im Server- und im Demo-Modus.

## 3. Mit PostgreSQL ausprobiert
| Schritt | Antwort |
|---|---|
| HT-10490 *falsche Adresse* | 400 `REASON_NOT_ALLOWED` |
| HT-10490 *nicht erreichbar*, keine Anrufe | 422 – *0 protokolliert* |
| 2 unbeantwortete Anrufe direkt nacheinander | 422 – *2 protokolliert*, aber nicht 2 Minuten auseinander |
| ersten Anruf 3 Minuten zurückgesetzt (Testdaten) | 200 `CANCELLED`, Filialbewertung **nicht** betroffen |
| HT-10492 *Filiale überlastet* | 200 `CANCELLED`, Filialbewertung betroffen |
| HT-10483 (*Fertig*) | 409 `WRONG_STATUS` |

## 4. Im Panel
Im Server-Modus ruft *Stornieren* im Bestellfenster diese API auf. Eine Ablehnung erscheint rot in der Sprache des Panels (z. B. *Für „Kunde nicht erreichbar“ sind 2 unbeantwortete Anrufe im Abstand von mindestens 2 Minuten nötig.*); nach Erfolg wechselt die Bestellung in den Tab *Storniert*, mit Grund und Hinweis zur Filialbewertung. Damit wird **jeder Schritt des Bestellfensters auf dem Server gespeichert**: Annahme, Anrufe, Fertig, Stornierung.

## 5. Tests
`OrderCancelTest` – 7 Tests: geteilte Bestellung zusammen storniert, abgelehnt wenn ein Teil fertig ist, überlastet ohne Anrufe, Gründe nur für den Kanal, kein Stornieren nach *Fertig*, *nicht erreichbar* (1 Anruf, 2 Anrufe 1 Minute auseinander, einer beantwortet, 2 Anrufe 2½ Minuten auseinander), *Artikel fehlt* mit Zustimmung.
