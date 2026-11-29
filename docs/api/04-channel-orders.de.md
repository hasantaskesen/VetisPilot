# API 04 – Signierte Bestellungen von einem Kanal

🇬🇧 [English](04-channel-orders.md) · 🇩🇪 **Deutsch** · 🇹🇷 [Türkçe](04-channel-orders.tr.md)

Wie HTGO Market und GK Market eine neue Bestellung an VetisPilot senden ([US-05](../analysis/03-user-stories.de.md), Regel [R5](../analysis/02-roles-permissions.de.md), Ausnahmen E1 – E4 in [04 – Bestellprozess §5](../analysis/04-order-process.de.md)). Code: [`backend/src/main/java/com/vetispilot/channel`](../../backend/src/main/java/com/vetispilot/channel).

## 1. Die Anfrage
```http
POST /api/v1/channels/HTGO/orders
X-VP-Timestamp: 1764444000
X-VP-Signature: 3f1c…e9   (Hex von HMAC-SHA256(Schlüssel, Zeitstempel + "." + Body))
Content-Type: application/json

{"orderNo": "HT-10490", "branchId": 2,
 "items": [{"sku": "DRY-001", "quantity": 2}, {"sku": "BAK-003", "quantity": 1}],
 "customerNote": "Ring twice"}
```
Kanäle **melden sich nicht an**. Die Signatur ist ihr Nachweis: Nur der Kanal und VetisPilot kennen den Schlüssel des Kanals (`CHANNEL_SECRET_HTGO` / `CHANNEL_SECRET_GK` in `.env`). Weicht ein Zeichen im Body, in der Zeit oder im Schlüssel ab, passt die Signatur nicht – wie ein Wachssiegel, das nur der Besitzer des Stempels machen kann.

## 2. Was passiert
| Prüfung | Antwort | Ausnahme |
|---|---|---|
| Signatur fehlt oder ist falsch | 401 `INVALID_SIGNATURE`, nichts gespeichert, `CHANNEL_SIGNATURE_INVALID` im Audit-Log | E1 |
| Zeitstempel fehlt oder ist älter als 5 Minuten | 401 `REQUEST_EXPIRED` – eine kopierte alte Anfrage kann nicht erneut gesendet werden | E1 |
| Bestellnummer schon bekannt (z. B. Wiederholung nach Netzfehler) | 200 mit der **ersten** Bestätigung, `duplicate: true`, keine Kopie | E2 |
| Filiale geschlossen | 409 `BRANCH_CLOSED` | E3 |
| Unbekanntes Produkt | 422 `UNKNOWN_PRODUCT`, nichts gespeichert | – |
| Produkt ohne Bestand / in diesem Kanal geschlossen | Bestellung **wird gespeichert**, `warnings: ["OUT_OF_STOCK:DRY-003", "CLOSED_IN_CHANNEL:SNK-001"]`; die Filiale entscheidet | E4 |
| Alles in Ordnung | 201, Status `PENDING`, Preis jeder Zeile = Katalogpreis in diesem Moment (US-14), Verlaufszeile *vom Kanal empfangen*, `ORDER_RECEIVED` im Audit-Log | – |

- Dasselbe Produkt zweimal in einer Bestellung wird eine Zeile mit der summierten Menge.
- Zwei Kopien im selben Moment: Der eindeutige Schlüssel der Datenbank lässt nur eine hinein, die andere bekommt die Bestätigung der ersten.
- Signaturen werden in konstanter Zeit verglichen, die Antwortzeit verrät also nichts.

## 3. Selbst ausprobieren
[`tools/SendChannelOrder.java`](../../tools/SendChannelOrder.java) verhält sich wie ein Kanal: Es signiert mit dem Schlüssel aus `.env` und sendet.
```powershell
java tools/SendChannelOrder.java HTGO HT-10490 2 DRY-001:2 BAK-003:1 --note "Ring twice"
java tools/SendChannelOrder.java HTGO HT-10491 2 DRY-001:1 --wrong-signature
java tools/SendChannelOrder.java products
java tools/SendChannelOrder.java HTGO next 2 BEV-003:2 HSH-006:1 BEV-006:3 DRY-001:2 --note "…"
```
`products` listet jeden Produktcode mit Name, Größe, Litern, Preis und Bestand; `next` statt einer Bestellnummer nimmt die nächste Nummer des Kanals (höchste bisher + 1, z. B. HT-10524), so bleiben die Nummern immer in Reihenfolge. Beide lesen die lokale Datenbank über Docker.

Mit PostgreSQL ausprobiert: neue Bestellung → 201 · dieselbe noch einmal → 200 `duplicate` · falsche Signatur → 401 · Joghurt ×5 bei Bestand 3 und Chips bei HTGO geschlossen → 201 mit zwei Warnungen · unbekanntes Produkt → 422 · GK-Bestellung → 201. Die neuen Bestellungen erscheinen sofort in der Liste *Offen* der Filiale ([API 03](03-orders.de.md)); die abgelehnten stehen nirgends in der Datenbank.

## 4. Tests
- `HmacSignerTest` – 4 Tests: gleiche Eingabe gleiche Signatur, geänderte Menge / Zeit / Schlüssel bricht sie, fehlende Signatur.
- `ChannelOrderServiceTest` – 9 Tests: E1 Signatur und Alter, unbekannter Kanal, neue Bestellung mit Katalogpreis, E2 bekannte Nummer, E3 geschlossene Filiale, unbekanntes Produkt, zusammengefasste Zeilen und E4-Warnungen.
- `ChannelOrderControllerTest` – 4 Tests: kein Anmelde-Token nötig, 201 / 200 / 401 / 400.

## 5. Bestellungen über 20 Liter werden sofort geteilt
Ein Kurier trägt höchstens **20 L** ([PD-08, US-46](../analysis/06-prototype-decisions.de.md)). Eine größere Bestellung wird **beim Eingang** geteilt, von der reinen Klasse [`CourierSplit`](../../backend/src/main/java/com/vetispilot/channel/CourierSplit.java) – mit denselben Schritten wie im Prototyp:

1. Zahl der Teile = Liter gesamt ÷ 20, aufgerundet;
2. eine Produktzeile bleibt ganz in einem Teil; nur eine Zeile, die allein über 20 L hat, wird in kuriergroße Stücke geteilt;
3. die Stücke gehen größte zuerst an den Teil, der am wenigsten trägt, so werden die Liter gleichmäßig verteilt; passt eines nicht, kommt ein Teil dazu.

Jeder Teil ist eine eigene Zeile mit **derselben Kanalnummer**: Teil 1 (`split_part = 1`), Teile 2, 3 … zeigen auf Teil 1 (`split_parent_id`). Jeder Teil hat eigene Zeilen, Summe und Verlauf, wird getrennt kommissioniert und fährt mit einem eigenen Kurier. Die Bestätigung nennt die Zahl der Teile (`"parts": 2`); dieselbe Bestellung noch einmal gesendet antwortet weiter mit `duplicate` (der eindeutige Schlüssel aus Migration V2 zählt Teil 1).

Mit dem Beispiel aus der Doku ausprobiert:
```powershell
java tools/SendChannelOrder.java HTGO HT-10510 2 BEV-003:3 HSH-006:1 BEV-006:4 DRY-001:4 SNK-001:2
```
| Teil | Zeilen | Liter | Summe |
|---|---|---|---|
| 1 | 3 × Wasser 5 L, 2 × Chips | 19,2 L | 9,55 € |
| 2 | Toilettenpapier, 4 × Cola, 4 × Milch | 17,4 L | 16,71 € |

Im Panel erscheinen beide Zeilen mit *(automatisch geteilte Bestellung · Teil 1 / 2)*. Tests: `CourierSplitTest` (5: beide Beispiele der Doku, eine Zeile allein zu groß, nichts geht verloren, nie über 20 L) und ein weiterer Fall in `ChannelOrderServiceTest`.

## 6. Noch nicht
Rabattpreise (PD-18) kommen mit der Rabatt-API; Statusmeldungen *unterwegs* / *zugestellt* vom Kanal (US-11) nutzen dieselbe Signatur.
