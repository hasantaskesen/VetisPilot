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
```
Tried on PostgreSQL: new order → 201 · same order again → 200 `duplicate` · wrong signature → 401 · yoghurt ×5 with stock 3 and chips closed in HTGO → 201 with two warnings · unknown product → 422 · GK order → 201. The new orders appear at once in the branch's *Pending* list ([API 03](03-orders.md)); the refused ones are nowhere in the database.

## 4. Tests
- `HmacSignerTest` – 4 tests: same input same signature, changed quantity / time / key breaks it, missing signature.
- `ChannelOrderServiceTest` – 9 tests: E1 signature and age, unknown channel, new order with catalog price, E2 known number, E3 closed branch, unknown product, merged lines and E4 warnings.
- `ChannelOrderControllerTest` – 4 tests: no login token needed, 201 / 200 / 401 / 400.

## 5. Not yet
Split orders above 20 L (US-46) and discounted prices (PD-18) are applied when they get their own API part; status messages *on the way* / *delivered* from the channel (US-11) follow the same signature.
