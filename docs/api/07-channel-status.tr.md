# API 07 – Kanaldan gelen durum mesajları

🇬🇧 [English](07-channel-status.md) · 🇩🇪 [Deutsch](07-channel-status.de.md) · 🇹🇷 **Türkçe**

Kanal, *Hazır*dan sonra siparişe ne olduğunu ve müşterinin uygulamada iptal ettiğini VetisPilot'a bildirir ([US-11](../analysis/03-user-stories.tr.md), US-12'nin kanal bölümü, [04 – Sipariş süreci §5](../analysis/04-order-process.tr.md) içindeki E6 – E8 istisnaları). Böylece bir siparişin hayatı tamamlanır: geldi → toplanıyor → hazır → yolda → teslim edildi. Kod: `ChannelStatusService`.

## 1. İstek
Yeni sipariş gibi imzalanır ([API 04](04-channel-orders.tr.md)):
```http
POST /api/v1/channels/HTGO/status
X-VP-Timestamp: …   X-VP-Signature: …
{"orderNo": "HT-10521", "part": 2, "status": "ON_THE_WAY", "courierName": "Ali D."}
```

## 2. Kurallar
| Mesaj | Hangi durumdan | Not |
|---|---|---|
| `ON_THE_WAY` | `READY` | kurye aldı; kurye adı geçmişe yazılır |
| `DELIVERED` | `ON_THE_WAY` | sipariş artık ciroya sayılır |
| `CANCELLED` + `CUSTOMER_CANCELLED` / `WRONG_ADDRESS` | `PENDING`, `PICKING` | E6: bölünmüş siparişin bütün kısımları birlikte; mağaza puanını asla etkilemez; panel *"Müşteri iptal etti – toplamayı bırak"* bandını gösterir |

| Durum | Cevap |
|---|---|
| bölünmüş siparişte *yolda* / *teslim edildi* için `part` yok | 400 `PART_REQUIRED` – her kısmın kendi kuryesi var |
| uymayan durum (ör. bekleyen siparişe *teslim edildi*) | 409 `STATUS_NOT_ALLOWED`, `CHANNEL_STATUS_REFUSED` olarak kaydedilir (E8) |
| müşteri *Hazır*dan sonra iptal ediyor | 409 – teslimattan sonra iade olarak işlenir (E7) |
| aynı mesaj iki kez | `"changed": false` ile 200 – hiçbir şey değişmez (ağ hatası sonrası tekrar) |

## 3. Kendin dene
```powershell
java tools/SendChannelOrder.java status HTGO HT-10483 - ON_THE_WAY --courier "Marek P."
java tools/SendChannelOrder.java status HTGO HT-10483 - DELIVERED
java tools/SendChannelOrder.java status HTGO HT-10521 2 ON_THE_WAY --courier "Ali D."
java tools/SendChannelOrder.java status GK GK-55161 - CANCELLED --reason CUSTOMER_CANCELLED
```
`-` "bölünmüş sipariş değil" demek; bölünmüş siparişte kısım numarasını yaz.

PostgreSQL'de denendi: HT-10483 yolda (geçmişte *Courier Marek P.*) → teslim edildi → tekrar teslim edildi `changed: false` · HT-10521 kısımsız → 400 · 2. kısım yolda → 200 · iptal edilmiş siparişe *teslim edildi* → 409 · 2. kısım yoldayken müşteri HT-10521'i iptal ediyor → 409 (E7) · GK-55161 müşteri tarafından iptal → 5 saniye içinde panelde bant, *İptal* sekmesinde *mağaza puanını etkilemez*.

## 4. Testler
`ChannelStatusServiceTest` – 8 test: yolda sonra teslim, reddedilip kaydedilme, aynı mesaj iki kez, bölünmüş siparişte kısım gerekli, müşterinin bütün kısımları iptali, *Hazır*dan sonra red, sadece kanal nedenleri, bilinmeyen sipariş.
