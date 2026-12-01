# API 09 – Satış raporu ve ana sayfa rakamları

🇬🇧 [English](09-reports.md) · 🇩🇪 [Deutsch](09-reports.de.md) · 🇹🇷 **Türkçe**

Ana sayfanın rakamları ve günlük, haftalık, aylık, yıllık satış raporu ([US-52](../analysis/03-user-stories.tr.md), [PD-15](../analysis/06-prototype-decisions.tr.md)); şubenin gerçek siparişlerinden sayılır. Kod: [`backend/src/main/java/com/vetispilot/report`](../../backend/src/main/java/com/vetispilot/report).

## 1. Uç noktalar
| Metot ve yol | Ne yapar |
|---|---|
| `GET /api/v1/reports?channel=HTGO&period=DAY` | bir kanalın raporu; `period` = `DAY` (varsayılan) · `WEEK` · `MONTH` · `YEAR` |
| `GET /api/v1/reports/home` | her kanal için: açık siparişler, karar bekleyen iadeler ve bugünün rakamları |

İkisi de giriş ister; şube her zaman token'dan gelir.

## 2. Dönemler ve çubuklar
| Dönem | Başlangıç – bitiş | Bir çubuk = |
|---|---|---|
| `DAY` | bugün | bir çalışma saati 08 – 21 (daha erken / geç siparişler ilk / son saate sayılır) |
| `WEEK` | bugün dahil son 7 gün | bir gün |
| `MONTH` | ayın 1'i – bugün | bir gün |
| `YEAR` | 1 Ocak – bugün | bir ay |

Gün ve saatler **Berlin saatine** göredir, sunucu başka bir saat diliminde çalışsa bile.

## 3. Her rakamın anlamı
| Rakam | Tanım |
|---|---|
| `orders` | dönemde gelen müşteri siparişleri; **bölünmüş sipariş bir kez sayılır** |
| `cancelled` | bunlardan iptal edilenler |
| `revenue` | iptal edilmemiş siparişler: hazır olunca **son tutar**, öncesinde sipariş edilen tutar |
| `returns` | dönemdeki iade talepleri |
| `refunds` · `netRevenue` | dönemde iade edilen para · ciro − iadeler |
| `avgBasket` | ciro ÷ (siparişler − iptaller); hiç kalmadıysa 0 |
| `topProducts` | iptal edilmemiş siparişlerde en çok satılan 5 ürün (adet) |

Örnek cevap (kısaltılmış):
```json
{"channel":"HTGO","period":"WEEK","from":"2026-11-25","to":"2026-12-01",
 "totals":{"orders":19,"revenue":102.72,"cancelled":10,"returns":3,"refunds":2.97,"netRevenue":99.75,"avgBasket":11.41},
 "buckets":[{"key":"2026-11-29","orders":18,"revenue":102.72,"cancelled":9,"returns":0}, …],
 "topProducts":[{"sku":"DRY-001","name":{"tr":"Tam Yağlı Süt %3,5", …},"brand":"Milvara","quantity":14}, …]}
```
Bilinmeyen dönem → 400 `UNKNOWN_PERIOD` · girişsiz → 401.

## 4. Testler
`ReportServiceTest` – 3 test: iptaller olmadan ortalama sepet, sıfıra bölme yok, bilinmeyen dönem reddedilir. PostgreSQL'de denendi: HTGO'nun günü, haftası ve yılı, iki kanalın ana sayfa rakamları, 400 ve 401.

## 5. Panelde
Sunucu modunda ana sayfa (*Günlük* kutuları) ve satış raporu bu API'yi kullanır: çubuklar, tablo, beş kutu ve en çok satanlar veritabanından gelir; ekran açıkken panel en fazla 4 saniyede bir yeniden sorar. Demo modunda rapor örnek rakamlarını korur.
