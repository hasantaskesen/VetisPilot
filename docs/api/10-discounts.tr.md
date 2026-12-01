# API 10 – Kanal başına süreli indirimler

🇬🇧 [English](10-discounts.md) · 🇩🇪 [Deutsch](10-discounts.de.md) · 🇹🇷 **Türkçe**

Şube, ürünleri **tek bir kanalda** belli bir süre için indirime koyar; böylece son tüketim tarihi yaklaşan ürünler çöpe gitmek yerine satılır ([US-54](../analysis/03-user-stories.tr.md), [PD-18](../analysis/06-prototype-decisions.tr.md)). Kod: [`backend/src/main/java/com/vetispilot/discount`](../../backend/src/main/java/com/vetispilot/discount).

## 1. Uç noktalar
| Metot ve yol | Ne yapar |
|---|---|
| `GET /api/v1/discounts?channel=HTGO` | önce çalışan indirimler (en erken biten önde), sonra en son biten 10 indirim |
| `POST /api/v1/discounts` | indirim başlatır → 201, indirim ve `skipped` (zaten başka bir indirimde olan ürünler) |
| `POST /api/v1/discounts/{id}/stop` | çalışan bir indirimi durdurur |

Hepsi giriş ister; şube token'dan gelir. Başlatma:
```json
{"channel": "HTGO", "scope": "BEST_BEFORE", "type": "PERCENT", "value": 30, "minutes": 120}
```
| Alan | Değerler |
|---|---|
| `scope` | `ALL` · `CATEGORY` (+ `category`, örn. `SWT`) · `PRODUCTS` (+ `skus`) · `BEST_BEFORE` (SKT'ye 0 – 3 gün; `skus` = sadece işaretlenenler) |
| `type` · `value` | `PERCENT` (0'dan büyük, en fazla 70) ya da `AMOUNT` (euro indirim) |
| `minutes` | 1 dakikadan 12 haftaya kadar |

## 2. Kurallar
| Kural | Nerede kontrol edilir | Cevap |
|---|---|---|
| en fazla %70 | backend **ve** veritabanındaki CHECK | 400 `INVALID_VALUE` |
| fiyat asla 0,01 €'nun altına inmez ve asla %70'ten fazla düşmez (euro tutarda da) | fiyat hesabı | – |
| **ürün ve kanal başına tek çalışan indirim**: zaten birinde olan ürün dışarıda kalır ve `skipped`'de listelenir | backend (şube ve kanal başına kilitle) **ve** V8 tetikleyicisi | hiç ürün kalmazsa 409 `ALL_IN_DISCOUNT` |
| sadece stoktaki ürünler; SKT'si geçmiş = satılmaz | backend | 422 `NO_PRODUCTS` |
| ürünler indirim başlarken **sabitlenir** | – | – |
| yeni sipariş indirimli fiyatı ve indirimi saklar (`order_items.discount_id`, US-14); durdurmak verilmiş siparişleri asla değiştirmez | sipariş alımı | – |
| durdurma sadece çalışırken | backend | 409 `NOT_RUNNING` · 404 |

Her başlatma ve durdurma denetim kaydına yazılır (`DISCOUNT_STARTED`, `DISCOUNT_STOPPED`).

## 3. PostgreSQL'de denendi
SKT −%30, 2 saat → 201, 4 ürün · *tüm ürünler* −%10 → 201, o 4 ürün `skipped`'de · SKT tekrar → 409 · %75 → 400 · GK tatlı kategorisi −0,50 € → 201 · HT-10527 siparişi: tam yağlı süt 1,29 € → **0,90 €**, kola 1,89 € → **1,70 €**, her satır kendi indirimiyle · durdur → 200, tekrar → 409, bilinmeyen → 404 · girişsiz → 401 · dolu bir ürünü doğrudan SQL ile eklemek → tetikleyiciden `DISCOUNT_OVERLAP`.

## 4. Testler
`DiscountServiceTest` – 7 test: %70'ten fazlası reddedilir, süre, dolu ürünler dışarıda kalır, hepsi dolu, ürün yok, bitmiş indirimi durdurma, fiyat kuralları (1,29 € − %30 = 0,90 €, en fazla %70 indirim, asla 0,01 €'nun altı değil).

## 5. Panelde
Sunucu modunda *İndirimler* ekranı bu API'yi kullanır: çalışan ve biten indirimler sunucudan gelir, *İndirimi başlat* ve *Durdur* orada kaydedilir, ürün listesindeki fiyat etiketleri de onlara uyar. Demo modunda ekran örnek indirimlerini korur.
