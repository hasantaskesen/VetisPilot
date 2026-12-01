# API 07 – Statusmeldungen vom Kanal

🇬🇧 [English](07-channel-status.md) · 🇩🇪 **Deutsch** · 🇹🇷 [Türkçe](07-channel-status.tr.md)

Der Kanal teilt VetisPilot mit, was nach *Fertig* mit einer Bestellung passiert ist und wann der Kunde in der App storniert ([US-11](../analysis/03-user-stories.de.md), der Kanalteil von US-12, Ausnahmen E6 – E8 in [04 – Bestellprozess §5](../analysis/04-order-process.de.md)). Damit ist das Leben einer Bestellung vollständig: eingegangen → Kommissionierung → fertig → unterwegs → zugestellt. Code: `ChannelStatusService`.

## 1. Die Anfrage
Genauso signiert wie eine neue Bestellung ([API 04](04-channel-orders.de.md)):
```http
POST /api/v1/channels/HTGO/status
X-VP-Timestamp: …   X-VP-Signature: …
{"orderNo": "HT-10521", "part": 2, "status": "ON_THE_WAY", "courierName": "Ali D."}
```

## 2. Regeln
| Meldung | Erlaubt ab | Hinweis |
|---|---|---|
| `ON_THE_WAY` | `READY` | Kurier hat abgeholt; der Name des Kuriers kommt in den Verlauf |
| `DELIVERED` | `ON_THE_WAY` | die Bestellung zählt ab jetzt zum Umsatz |
| `CANCELLED` + `CUSTOMER_CANCELLED` / `WRONG_ADDRESS` | `PENDING`, `PICKING` | E6: alle Teile einer geteilten Bestellung zusammen; zählt nie gegen die Filialbewertung; das Panel zeigt ein Banner *„Kunde hat storniert – Kommissionierung stoppen“* |

| Situation | Antwort |
|---|---|
| geteilte Bestellung ohne `part` bei *unterwegs* / *zugestellt* | 400 `PART_REQUIRED` – jeder Teil hat seinen eigenen Kurier |
| Status, der nicht passt (z. B. *zugestellt* bei einer offenen Bestellung) | 409 `STATUS_NOT_ALLOWED`, protokolliert als `CHANNEL_STATUS_REFUSED` (E8) |
| Kunde storniert nach *Fertig* | 409 – wird nach der Zustellung als Retoure behandelt (E7) |
| dieselbe Meldung zweimal | 200 mit `"changed": false` – nichts ändert sich (Wiederholung nach Netzfehler) |

## 3. Selbst ausprobieren
```powershell
java tools/SendChannelOrder.java status HTGO HT-10483 - ON_THE_WAY --courier "Marek P."
java tools/SendChannelOrder.java status HTGO HT-10483 - DELIVERED
java tools/SendChannelOrder.java status HTGO HT-10521 2 ON_THE_WAY --courier "Ali D."
java tools/SendChannelOrder.java status GK GK-55161 - CANCELLED --reason CUSTOMER_CANCELLED
```
`-` heißt „keine geteilte Bestellung“; bei einer geteilten Bestellung die Teilnummer schreiben.

Mit PostgreSQL ausprobiert: HT-10483 unterwegs (*Courier Marek P.* im Verlauf) → zugestellt → noch einmal zugestellt `changed: false` · HT-10521 ohne Teil → 400 · Teil 2 unterwegs → 200 · *zugestellt* bei einer stornierten Bestellung → 409 · Kunde storniert HT-10521, während Teil 2 unterwegs ist → 409 (E7) · GK-55161 vom Kunden storniert → Banner im Panel innerhalb von 5 Sekunden, Tab *Storniert* mit *zählt nicht zur Filialbewertung*.

## 4. Tests
`ChannelStatusServiceTest` – 8 Tests: unterwegs, dann zugestellt, abgelehnt und protokolliert, dieselbe Meldung zweimal, Teil nötig bei geteilten Bestellungen, Kundenstornierung aller Teile, abgelehnt nach *Fertig*, nur Kanalgründe, unbekannte Bestellung.
