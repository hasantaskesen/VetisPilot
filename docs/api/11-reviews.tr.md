# API 11 – Müşteri değerlendirmeleri

🇬🇧 [English](11-reviews.md) · 🇩🇪 [Deutsch](11-reviews.de.md) · 🇹🇷 **Türkçe**

Müşteriler teslimattan sonra kanal uygulamasında puan verir: **servis, lezzet ve teslimat** için 1 – 5 yıldız. Panel bunları sadece okur ([US-51](../analysis/03-user-stories.tr.md)). Kod: [`backend/src/main/java/com/vetispilot/review`](../../backend/src/main/java/com/vetispilot/review).

## 1. Uç nokta
| Metot ve yol | Ne yapar |
|---|---|
| `GET /api/v1/reviews?channel=HTGO` | şubenin ortalaması, yıldız dağılımı, üç kriter ve en yeni 20 değerlendirme |

Giriş ister; şube token'dan gelir. Bilinmeyen kanal → 404 · girişsiz → 401.

```json
{"channel":"GK","count":7,"average":4.4,"distribution":[4,2,1,0,0],
 "criteria":{"service":4.4,"taste":4.6,"delivery":4.1},
 "latest":[{"orderNo":"GK-55110","customerName":"Mia H.","service":3,"taste":4,"delivery":2,"overall":3.0,
            "comment":"Delivery took almost an hour.","createdAt":"2026-11-29T19:49:50Z"}, …]}
```

## 2. Hesaplama
| Rakam | Tanım |
|---|---|
| bir değerlendirmenin `overall`'ı | üç kriterinin ortalaması, tek ondalık (5, 5, 4 → 4,7) |
| `average` | bütün değerlendirmelerin genel yıldızlarının ortalaması |
| `distribution` | 5, 4, 3, 2, 1 yıldızlı değerlendirme sayısı – her biri **yuvarlanmış** genel yıldızına sayılır |
| `criteria` | kriter başına ortalama |

Gizlilik: kanaldan sadece ad ve soyadın baş harfi gelir (`customer_name`, V9 migration'ı). Metin, müşterinin yazdığı dilde kalır.

## 3. Demo veriler ve testler
[`V10__demo_reviews.sql`](../../backend/src/main/resources/db/demo/V10__demo_reviews.sql) son üç haftadan 14 teslim edilmiş sipariş (raporlar da bunları gösterir) ve Almanca, İngilizce, Türkçe 15 değerlendirme ekler. `ReviewServiceTest` genel yıldızları kontrol eder; PostgreSQL'de denendi: HTGO 8 değerlendirmeden 4,8, GK 7'den 4,4, 404 ve 401.

## 4. Panelde
Sunucu modunda ana sayfadaki yıldızlar ve *Değerlendirmeler* ekranı bu API'yi kullanır; metni olmayan değerlendirme sadece yıldızları gösterir. Demo modunda panel örnek puanlarını korur.
