# API 08 – Retouren, QR-Übergabe und Erstattung

🇬🇧 [English](08-returns.md) · 🇩🇪 **Deutsch** · 🇹🇷 [Türkçe](08-returns.tr.md)

Eine Retoure von der Anfrage des Kunden bis zum Geld auf der Karte ([US-18, US-19, US-47 – US-49](../analysis/03-user-stories.de.md), [PD-10 – PD-13](../analysis/06-prototype-decisions.de.md)). Code: [`backend/src/main/java/com/vetispilot/returns`](../../backend/src/main/java/com/vetispilot/returns).

## 1. Der Ablauf
```mermaid
flowchart LR
    A(["Kanal: Retourenanfrage<br/>(signiert)"]) --> B{"Filiale entscheidet"}
    B -->|ablehnen + Grund| R(["REJECTED"])
    B -->|genehmigen| C["Kurier: ASSIGNING → ON_WAY → AT_STORE<br/>(signierte Meldungen vom Kanal)"]
    C --> D["Filiale hakt jedes Produkt ab<br/>→ Einmal-QR-Code"]
    C -->|"kaputt, anders, fehlt"| X(["Übergabe REJECTED<br/>kein QR, keine Erstattung"])
    D --> E["Kurier scannt den Code<br/>(ohne Anmeldung)"]
    E --> F(["RECEIVED → Erstattung"])
```

## 2. Endpunkte
| Wer | Methode und Pfad | Was passiert |
|---|---|---|
| Kanal (signiert) | `POST /api/v1/channels/{code}/returns` | Retourenanfrage: `returnNo`, `orderNo`, `part`, `items`, `reasonCode`, `customerReason` |
| Kanal (signiert) | `POST /api/v1/channels/{code}/return-status` | Kurier `ON_WAY` / `AT_STORE`, mit `courierName` |
| Filiale (Anmeldung) | `GET /api/v1/returns?channel=&status=` | Liste mit Zeilen, Erstattung und Übergabe; offene zuerst |
| Filiale | `POST /api/v1/returns/{id}/approve` · `/reject {"reason"}` | Entscheidung (US-19); Ablehnung braucht einen Grund |
| Filiale | `POST /api/v1/returns/{id}/qr {"allChecked": true}` | Einmal-QR-Code, nur solange der Kurier **in der Filiale** ist |
| Filiale | `POST /api/v1/returns/{id}/refuse {"reason"}` | Ware kaputt / anders / fehlt: kein QR, keine Erstattung |
| Kurier (ohne Anmeldung) | `POST /api/v1/handover/preview` · `/confirm {"token"}` | wozu der Code gehört · gescannt: angenommen und erstattet |

## 3. Regeln
| Regel | Antwort bei Verstoß |
|---|---|
| nur eine **zugestellte** Bestellung (oder ein Teil) kann zurückgegeben werden | 409 `ORDER_NOT_DELIVERED` |
| nie mehr als zugestellt und noch nicht zurückgegeben (Teilretouren, US-47) | 422 `TOO_MANY` / `NOT_IN_ORDER` |
| dieselbe Anfrage zweimal | 200 `duplicate: true`, keine Kopie |
| Erstattung = zurückgegebene Menge × **Preis auf der Bestellzeile** (US-14) | – |
| Kurierschritte nur in Reihenfolge: ASSIGNING → ON_WAY → AT_STORE (Trigger aus V2) | 409 `WRONG_STATUS` |
| QR nur, solange der Kurier in der Filiale ist **und** jedes Produkt abgehakt ist | 409 `COURIER_NOT_AT_STORE`, 422 `ITEMS_NOT_CHECKED` |
| der Code ist zufällig (18 Bytes), wird **einmal** gezeigt; gespeichert wird nur sein SHA-256 | – |
| ein Code funktioniert **einmal** | 404 `INVALID_CODE` |
| Ablehnen bei der Übergabe braucht einen Grund, nur in der Filiale | 400 / 409 |

Jeder Schritt steht im Audit-Log (`RETURN_REQUESTED`, `RETURN_APPROVED`, `RETURN_QR_CREATED`, `RETURN_RECEIVED`, `RETURN_REFUNDED`, `RETURN_HANDOVER_REFUSED` …).

## 4. Selbst ausprobieren
```powershell
java tools/SendChannelOrder.java return HTGO R-501 HT-10483 - DAMAGED "Bottle burst" DRY-002:1
java tools/SendChannelOrder.java return-status HTGO R-501 ON_WAY --courier "Emre K."
java tools/SendChannelOrder.java return-status HTGO R-501 AT_STORE
java tools/SendChannelOrder.java courier <Code aus der QR-Antwort>
```
Mit PostgreSQL ausprobiert: Anfrage → 201, noch einmal → 200 `duplicate` · 5 Kaffee von 1 zugestellten → 422 · Bestellung noch *Fertig* → 409 · genehmigen → Übergabe *ASSIGNING* · QR zu früh → 409 · Kurier unterwegs, in der Filiale · QR ohne Haken → 422 · QR → Code mit 24 Zeichen · Kurier scannt → *RECEIVED*, Erstattungszeit gesetzt · noch einmal scannen → 404 · R-408 in der Filiale abgelehnt (*beide Flaschen offen*) → keine Erstattung. Demo-Retouren: [`db/demo/V7__demo_returns.sql`](../../backend/src/main/resources/db/demo/V7__demo_returns.sql).

## 5. Tests
`ReturnServiceTest` – 11 Tests: Entscheidungen, QR-Regeln, Zufallscode und gespeicherter Hash, Ablehnung, einmaliges Scannen, nur zugestellt, Grenzen bei Teilretouren, Kurierschritte.

## 6. Im Panel
Im Server-Modus nutzen die Bildschirme *Retouren* und *Retourenübergabe* diese API: Die Retouren des Servers ersetzen die Beispiele, *Genehmigen* / *Ablehnen* (mit Grund) und *bei der Übergabe ablehnen* werden auf dem Server gespeichert, wo der Kurier ist, meldet der Kanal (statt des Demo-Buttons steht ein Hinweis), und *QR-Code erstellen* zeigt den Einmalcode des Servers. Der QR-Code öffnet die Kurierseite `panel.html#courier=<Code>`: Sie fragt den Server, zu welcher Retoure der Code gehört, und bestätigt sie – ein zweiter Scan zeigt *Code ungültig*. Scannt der Kurier auf einem anderen Gerät, bekommt die Filiale innerhalb von 5 Sekunden ein Banner.

Im Browser ausprobiert: R-305 genehmigt → Kanal *unterwegs*, *in der Filiale* → Produkt abgehakt → QR → im Panel gescannt → Banner, Erstattung 0,49 € · R-296: QR erstellt, Kurierseite in einem zweiten Tab → bestätigt → erneut geöffnet → *ungültig* · R-415 mit Grund abgelehnt.
