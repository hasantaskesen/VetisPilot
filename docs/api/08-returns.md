# API 08 – Returns, QR handover and refund

🇬🇧 **English** · 🇩🇪 [Deutsch](08-returns.de.md) · 🇹🇷 [Türkçe](08-returns.tr.md)

A return from the customer's request to the money back on the card ([US-18, US-19, US-47 – US-49](../analysis/03-user-stories.md), [PD-10 – PD-13](../analysis/06-prototype-decisions.md)). Code: [`backend/src/main/java/com/vetispilot/returns`](../../backend/src/main/java/com/vetispilot/returns).

## 1. The flow
```mermaid
flowchart LR
    A(["Channel: return request<br/>(signed)"]) --> B{"Branch decides"}
    B -->|reject + reason| R(["REJECTED"])
    B -->|approve| C["Courier: ASSIGNING → ON_WAY → AT_STORE<br/>(signed messages from the channel)"]
    C --> D["Branch ticks every product<br/>→ one-time QR code"]
    C -->|"broken, different, missing"| X(["Handover REJECTED<br/>no QR, no refund"])
    D --> E["Courier scans the code<br/>(no login)"]
    E --> F(["RECEIVED → refund"])
```

## 2. Endpoints
| Who | Method and path | What it does |
|---|---|---|
| Channel (signed) | `POST /api/v1/channels/{code}/returns` | return request: `returnNo`, `orderNo`, `part`, `items`, `reasonCode`, `customerReason` |
| Channel (signed) | `POST /api/v1/channels/{code}/return-status` | courier `ON_WAY` / `AT_STORE`, with `courierName` |
| Branch (login) | `GET /api/v1/returns?channel=&status=` | list with lines, refund and handover; waiting ones first |
| Branch | `POST /api/v1/returns/{id}/approve` · `/reject {"reason"}` | decision (US-19); rejection needs a reason |
| Branch | `POST /api/v1/returns/{id}/qr {"allChecked": true}` | one-time QR code, only while the courier is **at the store** |
| Branch | `POST /api/v1/returns/{id}/refuse {"reason"}` | goods broken / different / missing: no QR, no refund |
| Courier (no login) | `POST /api/v1/handover/preview` · `/confirm {"token"}` | what the code belongs to · scanned: received and refunded |

## 3. Rules
| Rule | Answer if broken |
|---|---|
| only a **delivered** order (or part) can be returned | 409 `ORDER_NOT_DELIVERED` |
| never more than delivered and not already returned (partial returns, US-47) | 422 `TOO_MANY` / `NOT_IN_ORDER` |
| the same request twice | 200 `duplicate: true`, no copy |
| refund = returned quantity × **price on the order line** (US-14) | – |
| courier steps only in order: ASSIGNING → ON_WAY → AT_STORE (trigger of V2) | 409 `WRONG_STATUS` |
| QR only while the courier is at the store **and** every product is ticked | 409 `COURIER_NOT_AT_STORE`, 422 `ITEMS_NOT_CHECKED` |
| the code is random (18 bytes), shown **once**; only its SHA-256 is stored | – |
| a code works **once** | 404 `INVALID_CODE` |
| refusing at the handover needs a reason, only at the store | 400 / 409 |

Every step is written to the audit log (`RETURN_REQUESTED`, `RETURN_APPROVED`, `RETURN_QR_CREATED`, `RETURN_RECEIVED`, `RETURN_REFUNDED`, `RETURN_HANDOVER_REFUSED` …).

## 4. Try it yourself
```powershell
java tools/SendChannelOrder.java return HTGO R-501 HT-10483 - DAMAGED "Bottle burst" DRY-002:1
java tools/SendChannelOrder.java return-status HTGO R-501 ON_WAY --courier "Emre K."
java tools/SendChannelOrder.java return-status HTGO R-501 AT_STORE
java tools/SendChannelOrder.java courier <code from the QR answer>
```
Tried on PostgreSQL: request → 201, again → 200 `duplicate` · 5 coffees of 1 delivered → 422 · order still *Ready* → 409 · approve → handover *ASSIGNING* · QR too early → 409 · courier on the way, at the store · QR without ticks → 422 · QR → 24-character code · courier scans → *RECEIVED*, refund time set · scans again → 404 · R-408 refused at the store (*both bottles open*) → no refund. Demo returns: [`db/demo/V7__demo_returns.sql`](../../backend/src/main/resources/db/demo/V7__demo_returns.sql).

## 5. Tests
`ReturnServiceTest` – 11 tests: decisions, QR rules, random code and stored hash, refusal, scanning once, delivered only, partial return limits, courier steps.

## 6. In the panel
In server mode the *Returns* and *Return handover* screens use this API: the server's returns replace the sample ones, *Approve* / *Reject* (with reason) and *Refuse at the handover* are saved on the server, the courier's position comes from the channel (the demo button is replaced by a note), and *create QR code* shows the server's one-time code. The QR code opens the courier page `panel.html#courier=<code>`: it asks the server which return the code belongs to and confirms it – a second scan shows *code not valid*. When the courier scans on another device, the branch gets a banner within 5 seconds.

Tried in the browser: R-305 approved → channel *on the way*, *at the store* → product ticked → QR → scanned in the panel → banner, refund 0.49 € · R-296: QR made, courier page in a second tab → confirmed → opened again → *not valid* · R-415 rejected with a reason.
