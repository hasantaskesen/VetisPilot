# API 07 – Status messages from the channel

🇬🇧 **English** · 🇩🇪 [Deutsch](07-channel-status.de.md) · 🇹🇷 [Türkçe](07-channel-status.tr.md)

The channel tells VetisPilot what happened to an order after *Ready*, and when the customer cancels in the app ([US-11](../analysis/03-user-stories.md), the channel part of US-12, exceptions E6 – E8 in [04 – Order process §5](../analysis/04-order-process.md)). With this the life of an order is complete: received → picking → ready → on the way → delivered. Code: `ChannelStatusService`.

## 1. The request
Signed exactly like a new order ([API 04](04-channel-orders.md)):
```http
POST /api/v1/channels/HTGO/status
X-VP-Timestamp: …   X-VP-Signature: …
{"orderNo": "HT-10521", "part": 2, "status": "ON_THE_WAY", "courierName": "Ali D."}
```

## 2. Rules
| Message | Allowed from | Note |
|---|---|---|
| `ON_THE_WAY` | `READY` | courier picked up; the courier name goes into the history |
| `DELIVERED` | `ON_THE_WAY` | the order counts as revenue from now on |
| `CANCELLED` + `CUSTOMER_CANCELLED` / `WRONG_ADDRESS` | `PENDING`, `PICKING` | E6: all parts of a split order together; never counts against the store score; the panel shows a banner *"Customer cancelled – stop picking"* |

| Situation | Answer |
|---|---|
| split order without `part` for *on the way* / *delivered* | 400 `PART_REQUIRED` – every part has its own courier |
| status that does not fit (e.g. *delivered* for a waiting order) | 409 `STATUS_NOT_ALLOWED`, logged as `CHANNEL_STATUS_REFUSED` (E8) |
| customer cancels after *Ready* | 409 – handled as a return after delivery (E7) |
| the same message twice | 200 with `"changed": false` – nothing changes (network retry) |

## 3. Try it yourself
```powershell
java tools/SendChannelOrder.java status HTGO HT-10483 - ON_THE_WAY --courier "Marek P."
java tools/SendChannelOrder.java status HTGO HT-10483 - DELIVERED
java tools/SendChannelOrder.java status HTGO HT-10521 2 ON_THE_WAY --courier "Ali D."
java tools/SendChannelOrder.java status GK GK-55161 - CANCELLED --reason CUSTOMER_CANCELLED
```
`-` means "not a split order"; for a split order write the part number.

Tried on PostgreSQL: HT-10483 on the way (*Courier Marek P.* in the history) → delivered → delivered again `changed: false` · HT-10521 without part → 400 · part 2 on the way → 200 · *delivered* for a cancelled order → 409 · customer cancels HT-10521 while part 2 is on the way → 409 (E7) · GK-55161 cancelled by the customer → panel banner within 5 seconds, *Cancelled* tab with *does not affect the store score*.

## 4. Tests
`ChannelStatusServiceTest` – 8 tests: on the way then delivered, refused and logged, same message twice, part needed for split orders, customer cancel of all parts, refused after *Ready*, channel reasons only, unknown order.
