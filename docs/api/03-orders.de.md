# API 03 – Bestellungen (Teil 1: Liste, Details, Kommissionierung starten)

🇬🇧 [English](03-orders.md) · 🇩🇪 **Deutsch** · 🇹🇷 [Türkçe](03-orders.tr.md)

Der erste Teil der Bestell-API: die Bestellliste mit Status-Tabs ([US-07](../analysis/03-user-stories.de.md)), die Bestelldetails ([US-08](../analysis/03-user-stories.de.md)) und der erste Schritt der Filiale, *Kommissionierung starten* ([US-09](../analysis/03-user-stories.de.md)). Status und erlaubte Wechsel: [04 – Bestellprozess §1 – §3](../analysis/04-order-process.de.md). Code: [`backend/src/main/java/com/vetispilot/order`](../../backend/src/main/java/com/vetispilot/order).

## 1. Endpunkte
| Methode | Pfad | Was passiert |
|---|---|---|
| GET | `/api/v1/orders?channel=HTGO&tab=PENDING` | ein Tab der Bestellliste plus die Zahlen aller Tabs; ohne `channel` beide Kanäle |
| GET | `/api/v1/orders/{id}` | Bestelldetails: Zeilen (Name, Größe, Menge, Preis), Summe, Kundennotiz, Statusverlauf |
| POST | `/api/v1/orders/{id}/start` | Kommissionierung starten: `PENDING` → `PICKING` |

Alle Endpunkte brauchen das Anmelde-Token; die Filiale kommt aus dem Token, eine Bestellung einer anderen Filiale antwortet mit 404.

**Antwort der Liste (gekürzt)**
```json
{"tab": "PENDING",
 "counts": {"PENDING": 3, "PICKING": 1, "READY": 1, "ALL": 7, "CANCELLED": 1},
 "orders": [{"id": 20, "orderNo": "HT-10481", "splitPart": null, "channel": "HTGO", "status": "PENDING",
             "receivedAt": "…", "waitingMinutes": 13, "itemCount": 5, "total": 8.15}]}
```

## 2. Regeln
| Regel | Warum |
|---|---|
| Tabs **Offen · In Kommissionierung · Fertig · Alle · Storniert**; *Offen* öffnet zuerst | US-07 |
| *Offen* ist **älteste zuerst** sortiert, alle anderen Tabs neueste zuerst | die Bestellung, die am längsten wartet, kommt zuerst dran |
| `waitingMinutes` nur bei *offenen* Bestellungen | Grundlage für Wartestufen und Erinnerungen (US-42, US-43) |
| *Kommissionierung starten* geht nur bei einer *offenen* Bestellung, sonst 409 `WRONG_STATUS` | erlaubte Statuswechsel (04 §3) |
| Zwei Mitarbeitende klicken im selben Moment → genau einer gewinnt, der andere bekommt 409 | die Datenbank ändert die Zeile nur `WHERE status = 'PENDING'` |
| Jede Änderung: eine Zeile in `order_status_history` (wer, wann, von, nach) und `ORDER_PICKING_STARTED` im Audit-Log | US-08, Regel R4 |
| Unbekannter Tab → 400 `UNKNOWN_TAB`; Bestellung nicht in dieser Filiale → 404 `ORDER_NOT_FOUND` | klare Fehlercodes für das Panel |

## 3. Demodaten
[`db/demo/V5__demo_orders.sql`](../../backend/src/main/resources/db/demo/V5__demo_orders.sql) legt 11 Bestellungen an (7 HTGO, 4 GK) in jedem Status, mit Zeilen zum Katalogpreis, Kundennotizen und Statusverlauf (vom Kanal empfangen, von Nadia gestartet, von Lukas fertig gemeldet, vom Kanal unterwegs und zugestellt, von Mira storniert, weil die Filiale überlastet war). Die Zeiten werden ab dem Moment zurückgerechnet, in dem die Daten geladen werden.

## 4. Tests
- `OrderServiceTest` – 6 Tests: Standard-Tab und Tab-Zahlen, *Alle* ohne Filter, Wartezeit nur bei *Offen*, unbekannter Tab, andere Filiale, Start mit Verlauf und Audit, zweiter Klick → 409.
- `OrderControllerTest` – 4 Tests: Anmeldung nötig, JSON der Liste, 409, 404.
- Mit PostgreSQL ausprobiert: HTGO-Liste (3 offen, älteste zuerst), Details von HT-10481 mit drei Zeilen, Start → *In Kommissionierung von Nadia Brenner* im Verlauf, zweiter Start → 409, GK-Zahlen, unbekannter Tab → 400.

## 5. Das Panel nutzt diese API
Im Server-Modus ([API 01 §6](01-login.de.md)) zeigen die Bestellbildschirme die **echten Bestellungen** der Filiale statt der Beispielbestellungen:

- Nach der Anmeldung lädt das Panel alle Bestellungen und fragt danach alle **5 Sekunden**. Eine neue offene Bestellung – z. B. mit [`tools/SendChannelOrder.java`](../../tools/SendChannelOrder.java) gesendet – spielt den Ton des Kanals und zeigt das Banner *Neue Bestellung · GK Market*.
- Die Zeiten sind echt (Berliner Zeit); die Wartestufen (*wartet, verspätet, stark verspätet*) zählen ab dem echten Eingang.
- **Annehmen** ruft `POST /orders/{id}/start` auf; die Zeile wechselt erst nach der Zustimmung des Servers zu *In Kommissionierung*. War eine Kollegin schneller, sagt das Panel es und lädt neu.
- Das Bestellfenster zeigt die Kundennotiz. Anrufe, *Fertig* und *Stornieren* werden ebenfalls gespeichert ([API 05](05-ready-and-calls.de.md), [API 06](06-cancel.de.md)).

Im Browser ausprobiert: Nadia angemeldet → 6 offene HTGO-Bestellungen inkl. HT-10501 aus PowerShell → GK-55140 gesendet, während das Panel offen war → Banner innerhalb von 5 Sekunden → *Annehmen* → Datenbank: `PICKING`, Verlauf *Nadia Brenner*.

## 6. Nächste Teile
Signierte Bestellungen von den Kanälen sind fertig ([API 04](04-channel-orders.de.md)). Noch offen: *Fertig* mit Betragsschutz und Tüten (US-10, US-44, US-45), Stornierung mit den Anrufregeln (US-12) – erledigt in [API 05](05-ready-and-calls.de.md) und [API 06](06-cancel.de.md); geteilte Bestellungen in [API 04 §5](04-channel-orders.de.md).
