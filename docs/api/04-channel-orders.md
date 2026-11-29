# API 04 – Signed orders from a channel

🇬🇧 **English** · 🇩🇪 [Deutsch](04-channel-orders.de.md) · 🇹🇷 [Türkçe](04-channel-orders.tr.md)

How HTGO Market and GK Market send a new order to VetisPilot ([US-05](../analysis/03-user-stories.md), rule [R5](../analysis/02-roles-permissions.md), exceptions E1 – E4 in [04 – Order process §5](../analysis/04-order-process.md)). Code: [`backend/src/main/java/com/vetispilot/channel`](../../backend/src/main/java/com/vetispilot/channel).

## 1. The request
```http
POST /api/v1/channels/HTGO/orders
X-VP-Timestamp: 1764444000
X-VP-Signature: 3f1c…e9   (hex of HMAC-SHA256(key, timestamp + "." + body))
Content-Type: application/json

{"orderNo": "HT-10490", "branchId": 2,
 "items": [{"sku": "DRY-001", "quantity": 2}, {"sku": "BAK-003", "quantity": 1}],
 "customerNote": "Ring twice"}
```
Channels **do not log in**. The signature is their proof: only the channel and VetisPilot know the channel's key (`CHANNEL_SECRET_HTGO` / `CHANNEL_SECRET_GK` in `.env`). If one character of the body, the time or the key differs, the signature does not match – like a wax seal that only the owner of the stamp can make.

## 2. What happens
| Check | Answer | Exception |
|---|---|---|
| Signature missing or wrong | 401 `INVALID_SIGNATURE`, nothing saved, `CHANNEL_SIGNATURE_INVALID` in the audit log | E1 |
| Timestamp missing or older than 5 minutes | 401 `REQUEST_EXPIRED` – a copied old request cannot be sent again | E1 |
| Order number already known (e.g. network retry) | 200 with the **first** confirmation, `duplicate: true`, no copy | E2 |
| Branch closed | 409 `BRANCH_CLOSED` | E3 |
| Unknown product | 422 `UNKNOWN_PRODUCT`, nothing saved | – |
| Product out of stock / closed in this channel | order **is saved**, `warnings: ["OUT_OF_STOCK:DRY-003", "CLOSED_IN_CHANNEL:SNK-001"]`; the branch decides | E4 |
| Everything fine | 201, status `PENDING`, price of each line = catalog price at this moment (US-14), history row *received from the channel*, `ORDER_RECEIVED` in the audit log | – |

- The same product twice in one order becomes one line with the summed quantity.
- Two copies arriving at the very same moment: the database's unique key lets only one in, the other gets the confirmation of the first.
- Signatures are compared in constant time, so the answer time gives no hint.

## 3. Try it yourself
[`tools/SendChannelOrder.java`](../../tools/SendChannelOrder.java) acts like a channel: it signs with the key from `.env` and sends.
```powershell
java tools/SendChannelOrder.java HTGO HT-10490 2 DRY-001:2 BAK-003:1 --note "Ring twice"
java tools/SendChannelOrder.java HTGO HT-10491 2 DRY-001:1 --wrong-signature
java tools/SendChannelOrder.java products
java tools/SendChannelOrder.java HTGO next 2 BEV-003:2 HSH-006:1 BEV-006:3 DRY-001:2 --note "…"
```
`products` lists every product code with name, size, litres, price and stock; `next` instead of an order number takes the next number of the channel (highest so far + 1, e.g. HT-10524), so the numbers always stay in order. Both read the local database through Docker.

Tried on PostgreSQL: new order → 201 · same order again → 200 `duplicate` · wrong signature → 401 · yoghurt ×5 with stock 3 and chips closed in HTGO → 201 with two warnings · unknown product → 422 · GK order → 201. The new orders appear at once in the branch's *Pending* list ([API 03](03-orders.md)); the refused ones are nowhere in the database.

## 4. Tests
- `HmacSignerTest` – 4 tests: same input same signature, changed quantity / time / key breaks it, missing signature.
- `ChannelOrderServiceTest` – 9 tests: E1 signature and age, unknown channel, new order with catalog price, E2 known number, E3 closed branch, unknown product, merged lines and E4 warnings.
- `ChannelOrderControllerTest` – 4 tests: no login token needed, 201 / 200 / 401 / 400.

## 5. Orders over 20 litres are split at once
One courier carries at most **20 L** ([PD-08, US-46](../analysis/06-prototype-decisions.md)). A bigger order is split **when it arrives**, by the pure class [`CourierSplit`](../../backend/src/main/java/com/vetispilot/channel/CourierSplit.java) – the same steps as in the prototype:

1. number of parts = total litres ÷ 20, rounded up;
2. a product line stays whole in one part; only a line that alone is over 20 L is cut into courier-sized pieces;
3. pieces go biggest first to the part that carries the least, so the litres are shared evenly; if one does not fit, one more part is added.

Every part is its own row with the **same channel number**: part 1 (`split_part = 1`), parts 2, 3 … point to part 1 (`split_parent_id`). Each part has its own lines, total and history, is picked separately and goes with its own courier. The confirmation says how many parts there are (`"parts": 2`); the same order sent again still answers `duplicate` (the unique key of migration V2 counts part 1).

Tried with the example of the docs:
```powershell
java tools/SendChannelOrder.java HTGO HT-10510 2 BEV-003:3 HSH-006:1 BEV-006:4 DRY-001:4 SNK-001:2
```
| Part | Lines | Litres | Total |
|---|---|---|---|
| 1 | 3 × water 5 L, 2 × chips | 19.2 L | 9.55 € |
| 2 | toilet paper, 4 × cola, 4 × milk | 17.4 L | 16.71 € |

In the panel both rows appear with *(automatically split order · part 1 / 2)*. Tests: `CourierSplitTest` (5: both examples of the docs, one line too big alone, nothing lost, never over 20 L) and one more case in `ChannelOrderServiceTest`.

## 6. Not yet
Discounted prices (PD-18) come with the discount API; status messages *on the way* / *delivered* from the channel (US-11) will use the same signature.
