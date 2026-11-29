# API 05 – Fertig mit Betragsschutz, Anrufe beim Kunden

🇬🇧 [English](05-ready-and-calls.md) · 🇩🇪 **Deutsch** · 🇹🇷 [Türkçe](05-ready-and-calls.tr.md)

Der zweite Teil der Bestell-API: Die Mitarbeiterin meldet eine kommissionierte Bestellung als *Fertig* ([US-10](../analysis/03-user-stories.de.md)), der **Betragsschutz** prüft das Ergebnis ([US-44, US-45, PD-06, PD-07](../analysis/06-prototype-decisions.de.md)) und jeder Anruf beim Kunden wird protokolliert (US-35). Code: [`AmountProtection`](../../backend/src/main/java/com/vetispilot/order/AmountProtection.java), [`OrderService`](../../backend/src/main/java/com/vetispilot/order/OrderService.java).

## 1. Endpunkte
| Methode | Pfad | Was passiert |
|---|---|---|
| POST | `/api/v1/orders/{id}/calls` | Anruf protokollieren: `{"purpose": "MISSING_ITEM", "result": "REACHED", "answer": "AGREED_REMOVAL", "note": "…"}` |
| POST | `/api/v1/orders/{id}/ready` | `PICKING` → `READY`: `{"bags": 1, "lines": [{"sku": "PRD-001", "picked": 1, "weightKg": 1.04}, …], "customerOk": true}` |

`purpose`: MISSING_ITEM · WEIGHT · AMOUNT_DROP · CANCELLATION · `result`: REACHED · NO_ANSWER · `answer` nur bei REACHED. Die Bestelldetails ([API 03](03-orders.de.md)) zeigen jetzt auch die Anrufe und pro Zeile die kommissionierte Menge, das Gewicht und den Endbetrag.

## 2. Die Prüfungen, in dieser Reihenfolge
| # | Regel | Antwort bei Verstoß |
|---|---|---|
| 1 | nur eine Bestellung *in Kommissionierung* kann fertig werden | 409 `WRONG_STATUS` |
| 2 | jede Bestellzeile genau einmal, nie mehr als bestellt | 400 `LINES_INCOMPLETE` / `UNKNOWN_LINE` / `DUPLICATE_LINE`, 422 `PICKED_MORE_THAN_ORDERED` |
| 3 | ein gewogenes Produkt braucht sein Gewicht, innerhalb **±10 %** des bestellten Gewichts | 422 `WEIGHT_MISSING` / `WEIGHT_OUT_OF_RANGE` |
| 4 | Produktsumme höchstens **+15 %** des Bestellwerts – harte Grenze, auch mit Zustimmung des Kunden | 422 `AMOUNT_TOO_HIGH` |
| 5 | ein fehlendes Produkt oder ein Minus von mehr als **15 %** braucht mindestens **1 protokollierten Anruf** … | 422 `CALL_NEEDED` |
| 6 | … **und** den Haken *Kunde informiert und einverstanden* | 422 `CUSTOMER_APPROVAL_NEEDED` |

Danach in einer Transaktion: Zeilen als `PICKED` / `PARTIAL` / `REMOVED` gespeichert (fehlende mit Kundenentscheidung `APPROVED` und 0 €), gewogene Zeilen nach dem gewogenen kg berechnet, `final_amount` = Produkte + Tüten × Tütenpreis der Filiale, `customer_ok_at/by`, wenn die Zustimmung nötig war, Verlaufszeile und `ORDER_READY` im Audit-Log. Zwei Mitarbeitende im selben Moment: Nur einer gewinnt, wie beim *Start*.

**Warum diese Reihenfolge:** Ein falsches Gewicht ist ein Tippfehler und muss zuerst korrigiert werden; nur eine richtige Summe kann mit den Grenzen verglichen werden; der Kunde wird nur zu echten Änderungen gefragt.

## 3. Mit PostgreSQL ausprobiert – das Bananen-Beispiel
HT-10482: 2 × Milch 1,29 €, 1 Croissant 2,49 €, 1 kg Bananen 1,69 € (bestellt 6,76 €).

| Schritt | Antwort |
|---|---|
| Bananen mit **15 kg** gewogen | 422 `WEIGHT_OUT_OF_RANGE` – *erlaubt 0,90 – 1,10 kg* |
| Croissants ausverkauft, noch kein Anruf | 422 `CALL_NEEDED` – *Summe unter 5,75 €* |
| Anruf protokolliert: erreicht, mit Entfernen einverstanden | 201 |
| Fertig ohne Haken | 422 `CUSTOMER_APPROVAL_NEEDED` |
| Fertig mit Haken, Bananen 1,04 kg, 1 Tüte | 200 `READY`, **4,59 €** = 2,58 + 1,76 (1,69 × 1,04) + 0,25 |

In der Datenbank: Croissant `REMOVED`, Entscheidung `APPROVED`, 0,00 €; Bananen `PICKED` 1,040 kg, 1,76 €; Bestellung bestätigt von *Nadia Brenner*.

## 4. Tests
- `AmountProtectionTest` – 7 Tests mit den Zahlen der Tabelle in der Doku (7,00 € → max. 8,05 €, Zustimmung unter 5,95 €), 15 kg Bananen, Preis nach Gewicht, fehlendes Gewicht, fehlendes Produkt, Minus-Grenze, Rand bei +15 %.
- `OrderReadyTest` – 9 Tests: Status, Zeilen, Gewicht, Anruf- und Haken-Regel, was gespeichert wird, Anrufregeln.

## 5. Das Panel nutzt diese API
Im Server-Modus ruft das Bestellfenster diese API auf. *Kunden anrufen* fragt zuerst nach dem Ergebnis (*Erreicht, einverstanden* / *Nicht erreicht*) und speichert es; *Fertig* prüft dieselben Regeln sofort im Browser und sendet dann kommissionierte Zeilen, Gewichte, Tüten und den Haken an den Server. Eine Ablehnung des Servers erscheint rot im Fenster. Ausprobiert mit HT-10483 (Kaffee kommissioniert, 1 von 2 Milch): ohne Anruf gesperrt → Anruf *erreicht* → Haken → *Fertig* 7,43 € = 5,99 + 1,19 + 0,25; Datenbank: Milch `PARTIAL` `APPROVED`, bestätigt von Lukas Hartmann, Anruf `MISSING_ITEM REACHED AGREED_REMOVAL`. Stornierung: [API 06](06-cancel.de.md); geteilte Bestellungen: [API 04 §5](04-channel-orders.de.md).
