# API 05 – Tutar korumalı Hazır, müşteri aramaları

🇬🇧 [English](05-ready-and-calls.md) · 🇩🇪 [Deutsch](05-ready-and-calls.de.md) · 🇹🇷 **Türkçe**

Sipariş API'sinin ikinci bölümü: çalışan toplanan siparişi *Hazır* yapar ([US-10](../analysis/03-user-stories.tr.md)), **tutar koruması** sonucu kontrol eder ([US-44, US-45, PD-06, PD-07](../analysis/06-prototype-decisions.tr.md)) ve müşteriye yapılan her arama kaydedilir (US-35). Kod: [`AmountProtection`](../../backend/src/main/java/com/vetispilot/order/AmountProtection.java), [`OrderService`](../../backend/src/main/java/com/vetispilot/order/OrderService.java).

## 1. Uç noktalar
| Metot | Yol | Ne yapar |
|---|---|---|
| POST | `/api/v1/orders/{id}/calls` | aramayı kaydet: `{"purpose": "MISSING_ITEM", "result": "REACHED", "answer": "AGREED_REMOVAL", "note": "…"}` |
| POST | `/api/v1/orders/{id}/ready` | `PICKING` → `READY`: `{"bags": 1, "lines": [{"sku": "PRD-001", "picked": 1, "weightKg": 1.04}, …], "customerOk": true}` |

`purpose`: MISSING_ITEM · WEIGHT · AMOUNT_DROP · CANCELLATION · `result`: REACHED · NO_ANSWER · `answer` sadece REACHED'de. Sipariş detayı ([API 03](03-orders.tr.md)) artık aramaları ve her satır için toplanan adedi, ağırlığı ve son tutarı da gösteriyor.

## 2. Kontroller, bu sırayla
| # | Kural | Uyulmazsa cevap |
|---|---|---|
| 1 | sadece *Toplanıyor* durumundaki sipariş hazır olabilir | 409 `WRONG_STATUS` |
| 2 | her sipariş satırı tam bir kez, asla siparişten fazla değil | 400 `LINES_INCOMPLETE` / `UNKNOWN_LINE` / `DUPLICATE_LINE`, 422 `PICKED_MORE_THAN_ORDERED` |
| 3 | tartılı ürün ağırlığını ister, sipariş ağırlığının **±%10**'u içinde | 422 `WEIGHT_MISSING` / `WEIGHT_OUT_OF_RANGE` |
| 4 | ürün toplamı sipariş tutarının en fazla **+%15**'i – müşteri onaylasa bile kesin sınır | 422 `AMOUNT_TOO_HIGH` |
| 5 | eksik ürün ya da **%15**'ten fazla düşüş en az **1 kayıtlı arama** ister … | 422 `CALL_NEEDED` |
| 6 | … **ve** *müşteri bilgilendirildi ve onayladı* tikini | 422 `CUSTOMER_APPROVAL_NEEDED` |

Sonra tek bir transaction içinde: satırlar `PICKED` / `PARTIAL` / `REMOVED` olarak kaydedilir (eksikler müşteri kararı `APPROVED` ve 0 € ile), tartılı satırlar tartılan kg'a göre hesaplanır, `final_amount` = ürünler + poşet × şubenin poşet ücreti, onay gerektiyse `customer_ok_at/by`, geçmiş satırı ve denetim kaydında `ORDER_READY`. İki çalışan aynı anda: *başlat*taki gibi sadece biri kazanır.

**Neden bu sıra:** yanlış ağırlık bir yazım hatasıdır, önce düzeltilmeli; sadece doğru bir toplam sınırlarla karşılaştırılabilir; müşteriye sadece gerçek değişiklikler sorulur.

## 3. PostgreSQL'de denendi – muz örneği
HT-10482: 2 × süt 1,29 €, 1 kruvasan 2,49 €, 1 kg muz 1,69 € (sipariş 6,76 €).

| Adım | Cevap |
|---|---|
| muz **15 kg** tartıldı | 422 `WEIGHT_OUT_OF_RANGE` – *izin verilen 0,90 – 1,10 kg* |
| kruvasan bitmiş, henüz arama yok | 422 `CALL_NEEDED` – *toplam 5,75 €'nun altında* |
| arama kaydedildi: ulaşıldı, çıkarılmasını onayladı | 201 |
| tiksiz hazır | 422 `CUSTOMER_APPROVAL_NEEDED` |
| tikle hazır, muz 1,04 kg, 1 poşet | 200 `READY`, **4,59 €** = 2,58 + 1,76 (1,69 × 1,04) + 0,25 |

Veritabanında: kruvasan `REMOVED`, karar `APPROVED`, 0,00 €; muz `PICKED` 1,040 kg, 1,76 €; siparişi onaylayan *Nadia Brenner*.

## 4. Testler
- `AmountProtectionTest` – belgedeki tablonun sayılarıyla 7 test (7,00 € → en fazla 8,05 €, 5,95 €'nun altında onay), 15 kg muz, ağırlığa göre fiyat, eksik ağırlık, eksik ürün, düşüş sınırı, +%15 kenarı.
- `OrderReadyTest` – 9 test: durum, satırlar, ağırlık, arama ve tik kuralı, kaydedilenler, arama kuralları.

## 5. Panel bu API'yi kullanıyor
Sunucu modunda sipariş penceresi bu API'yi çağırır. *Müşteriyi ara* önce sonucu sorar (*Ulaşıldı, onay verdi* / *Cevap yok*) ve kaydeder; *Hazır* aynı kuralları hemen tarayıcıda kontrol eder, sonra toplanan satırları, ağırlıkları, poşetleri ve tiki sunucuya gönderir. Sunucunun reddi pencerede kırmızı görünür. HT-10483 ile denendi (kahve toplandı, 2 sütten 1'i): aramasız engellendi → arama *ulaşıldı* → tik → *Hazır* 7,43 € = 5,99 + 1,19 + 0,25; veritabanı: süt `PARTIAL` `APPROVED`, onaylayan Lukas Hartmann, arama `MISSING_ITEM REACHED AGREED_REMOVAL`. İptal: [API 06](06-cancel.tr.md); bölünen siparişler: [API 04 §5](04-channel-orders.tr.md).
