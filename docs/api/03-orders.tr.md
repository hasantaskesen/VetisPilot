# API 03 – Siparişler (1. bölüm: liste, detay, toplamaya başla)

🇬🇧 [English](03-orders.md) · 🇩🇪 [Deutsch](03-orders.de.md) · 🇹🇷 **Türkçe**

Sipariş API'sinin ilk bölümü: durum sekmeli sipariş listesi ([US-07](../analysis/03-user-stories.tr.md)), sipariş detayı ([US-08](../analysis/03-user-stories.tr.md)) ve şubenin ilk adımı *toplamaya başla* ([US-09](../analysis/03-user-stories.tr.md)). Durumlar ve izin verilen geçişler: [04 – Sipariş süreci §1 – §3](../analysis/04-order-process.tr.md). Kod: [`backend/src/main/java/com/vetispilot/order`](../../backend/src/main/java/com/vetispilot/order).

## 1. Uç noktalar
| Metot | Yol | Ne yapar |
|---|---|---|
| GET | `/api/v1/orders?channel=HTGO&tab=PENDING` | sipariş listesinin bir sekmesi ve bütün sekmelerin sayıları; `channel` yoksa iki kanal birden |
| GET | `/api/v1/orders/{id}` | sipariş detayı: satırlar (ad, boyut, adet, fiyat), toplam, müşteri notu, durum geçmişi |
| POST | `/api/v1/orders/{id}/start` | toplamaya başla: `PENDING` → `PICKING` |

Bütün uç noktalar giriş token'ı ister; şube token'dan gelir, başka şubenin siparişi 404 döner.

**Liste cevabı (kısaltılmış)**
```json
{"tab": "PENDING",
 "counts": {"PENDING": 3, "PICKING": 1, "READY": 1, "ALL": 7, "CANCELLED": 1},
 "orders": [{"id": 20, "orderNo": "HT-10481", "splitPart": null, "channel": "HTGO", "status": "PENDING",
             "receivedAt": "…", "waitingMinutes": 13, "itemCount": 5, "total": 8.15}]}
```

## 2. Kurallar
| Kural | Neden |
|---|---|
| Sekmeler **Bekliyor · Toplanıyor · Hazır · Tümü · İptal**; ilk *Bekliyor* açılır | US-07 |
| *Bekliyor* **en eski önce**, diğer sekmeler en yeni önce sıralanır | en uzun bekleyen sipariş ilk ele alınır |
| `waitingMinutes` sadece *bekleyen* siparişlerde | bekleme seviyeleri ve hatırlatmaların temeli (US-42, US-43) |
| *Toplamaya başla* sadece *bekleyen* siparişte çalışır, yoksa 409 `WRONG_STATUS` | izin verilen durum geçişleri (04 §3) |
| İki çalışan aynı anda tıklarsa → tam olarak biri kazanır, diğeri 409 alır | veritabanı satırı sadece `WHERE status = 'PENDING'` ise değiştirir |
| Her değişiklik: `order_status_history`'de bir satır (kim, ne zaman, neden, neye) ve denetim kaydında `ORDER_PICKING_STARTED` | US-08, kural R4 |
| Bilinmeyen sekme → 400 `UNKNOWN_TAB`; bu şubede olmayan sipariş → 404 `ORDER_NOT_FOUND` | panel için net hata kodları |

## 3. Demo verisi
[`db/demo/V5__demo_orders.sql`](../../backend/src/main/resources/db/demo/V5__demo_orders.sql) her durumda 11 sipariş ekler (7 HTGO, 4 GK): katalog fiyatıyla satırlar, müşteri notları ve durum geçmişi (kanaldan geldi, Nadia toplamaya başladı, Lukas hazır yaptı, kanal yolda ve teslim edildi dedi, Mira şube çok yoğun olduğu için iptal etti). Saatler, verinin yüklendiği andan geriye doğru sayılır.

## 4. Testler
- `OrderServiceTest` – 6 test: varsayılan sekme ve sekme sayıları, filtresiz *Tümü*, bekleme süresi sadece *Bekliyor*'da, bilinmeyen sekme, başka şube, geçmiş ve denetim kaydıyla başlatma, ikinci tıklama → 409.
- `OrderControllerTest` – 4 test: giriş gerekli, liste JSON'u, 409, 404.
- PostgreSQL'de denendi: HTGO listesi (3 bekleyen, en eski önce), HT-10481'in üç satırlı detayı, başlat → geçmişte *Nadia Brenner toplamaya başladı*, ikinci başlatma → 409, GK sayıları, bilinmeyen sekme → 400.

## 5. Sonraki bölümler
Kanaldan imzalı sipariş almak (US-05, HMAC), tutar korumalı ve poşetli *Hazır* (US-10, US-44, US-45), arama kurallarıyla iptal (US-12), bölünen siparişler (US-46) ve panelin sipariş ekranlarının bu API'yi kullanması.
