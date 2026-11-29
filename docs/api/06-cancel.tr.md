# API 06 – Şubenin iptal etmesi

🇬🇧 [English](06-cancel.md) · 🇩🇪 [Deutsch](06-cancel.de.md) · 🇹🇷 **Türkçe**

Şube açık bir siparişi bir nedenle iptal eder; buna izin verilip verilmeyeceğine kayıtlı aramalar karar verir ([US-12](../analysis/03-user-stories.tr.md), [PD-09](../analysis/06-prototype-decisions.tr.md), kural A5). Aramalar [API 05](05-ready-and-calls.tr.md) ile kaydedilir. Kod: `OrderService.cancel`.

## 1. Uç nokta
```http
POST /api/v1/orders/{id}/cancel
{"reason": "CUSTOMER_UNREACHABLE"}
```
Cevap: iptal edilen sipariş ([API 03](03-orders.tr.md)'teki gibi) ya da bir hata kodu.

## 2. Kurallar
| Neden | Ne zaman izinli | Mağaza puanı |
|---|---|---|
| `BRANCH_OVERLOADED` | hemen, arama gerekmez | **etkiler** |
| `CUSTOMER_UNREACHABLE` | **en az 2 dakika arayla 2 cevapsız arama** | etkilemez |
| `ITEM_MISSING` | en az 2 dakika arayla 2 arama **ya da** müşterinin iptali onayladığı bir arama | etkiler |
| `WRONG_ADDRESS`, `CUSTOMER_CANCELLED` | şubeden asla – bunları sadece kanal gönderir | – |

| Durum | Cevap |
|---|---|
| neden şubeye sunulmuyor | 400 `REASON_NOT_ALLOWED` |
| sipariş *Hazır* ya da sonrası | 409 `WRONG_STATUS` (kural A5: iptal *Hazır*da biter) |
| arama kuralı sağlanmadı | kayıtlı arama sayısıyla 422 `CALLS_NEEDED` |
| her şey yolunda | 200; durum `CANCELLED`, `cancelled_by = BRANCH`, nedenli geçmiş satırı, denetim kaydında `ORDER_CANCELLED` |

**Bir kapıda iki kilit:** servis kuralları kontrol eder ve anlaşılır bir mesaj verir; veritabanı tetikleyicisi `orders_cancel_guard` (V2 migration'ı) onları **bir kez daha** kontrol eder ve mağaza puanına kendisi karar verir. Hatalı bir program bile aramasız iptal edemez ya da puanı etkileyen bir iptali gizleyemez.

**Bölünmüş siparişler (test ederken bulundu):** müşteri için bölünmüş sipariş tek bir sipariştir. Bir kısım iptal edilince **açık olan bütün kısımlar birlikte** iptal edilir; bir kısım zaten *Hazır* ya da sonrasındaysa hiçbiri iptal edilemez → 409 `PART_NOT_OPEN`. Bütün kısımların aramaları birlikte sayılır – veritabanı tetikleyicisi de V6 migration'ıyla aynı kuralı aldı. Denendi: HT-10521'in 2. kısmı hazır → 1. kısmı iptal etmek reddedildi; HT-10522'nin 2. kısmında aramalar kayıtlı → 1. kısımda *ulaşılamadı* iki kısmı da iptal etti (2. kısmın geçmişi: *with part 1*). Panel pencerede *"Bu sipariş 2 kısma bölünmüş. İptal edersen bütün kısımlar birlikte iptal edilir."* gösteriyor; sunucu ve demo modunda.

## 3. PostgreSQL'de denendi
| Adım | Cevap |
|---|---|
| HT-10490 *yanlış adres* | 400 `REASON_NOT_ALLOWED` |
| HT-10490 *ulaşılamadı*, arama yok | 422 – *0 kayıtlı* |
| art arda 2 cevapsız arama | 422 – *2 kayıtlı*, ama 2 dakika arayla değil |
| ilk arama 3 dakika geriye alındı (test verisi) | 200 `CANCELLED`, mağaza puanı **etkilenmedi** |
| HT-10492 *şube çok yoğun* | 200 `CANCELLED`, mağaza puanı etkilendi |
| HT-10483 (*Hazır*) | 409 `WRONG_STATUS` |

## 4. Panelde
Sunucu modunda sipariş penceresindeki *İptal* bu API'yi çağırır. Ret, panelin dilinde kırmızı görünür (ör. *"Müşteriye ulaşılamadı" için en az 2 dakika arayla 2 cevapsız arama gerekiyor.*); başarılı olunca sipariş, neden ve mağaza puanı notuyla *İptal* sekmesine geçer. Böylece **sipariş penceresinin her adımı sunucuya kaydediliyor**: kabul, aramalar, hazır, iptal.

## 5. Testler
`OrderCancelTest` – 7 test: bölünmüş sipariş birlikte iptal, bir kısım hazırsa red, aramasız şube çok yoğun, sadece kanala ait nedenler, *Hazır*dan sonra iptal yok, *ulaşılamadı* (1 arama, 1 dakika arayla 2 arama, biri cevaplanmış, 2½ dakika arayla 2 arama), onaylı *ürün stokta yok*.
