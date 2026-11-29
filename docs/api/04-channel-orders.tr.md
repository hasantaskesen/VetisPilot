# API 04 – Kanaldan gelen imzalı siparişler

🇬🇧 [English](04-channel-orders.md) · 🇩🇪 [Deutsch](04-channel-orders.de.md) · 🇹🇷 **Türkçe**

HTGO Market ve GK Market'in VetisPilot'a yeni siparişi nasıl gönderdiği ([US-05](../analysis/03-user-stories.tr.md), kural [R5](../analysis/02-roles-permissions.tr.md), [04 – Sipariş süreci §5](../analysis/04-order-process.tr.md) içindeki E1 – E4 istisnaları). Kod: [`backend/src/main/java/com/vetispilot/channel`](../../backend/src/main/java/com/vetispilot/channel).

## 1. İstek
```http
POST /api/v1/channels/HTGO/orders
X-VP-Timestamp: 1764444000
X-VP-Signature: 3f1c…e9   (HMAC-SHA256(anahtar, zaman damgası + "." + gövde) değerinin hex hâli)
Content-Type: application/json

{"orderNo": "HT-10490", "branchId": 2,
 "items": [{"sku": "DRY-001", "quantity": 2}, {"sku": "BAK-003", "quantity": 1}],
 "customerNote": "Ring twice"}
```
Kanallar **giriş yapmaz**. Kanıtları imzadır: kanalın anahtarını sadece kanal ve VetisPilot bilir (`.env` içinde `CHANNEL_SECRET_HTGO` / `CHANNEL_SECRET_GK`). Gövdede, zamanda ya da anahtarda tek bir karakter farklıysa imza tutmaz – sadece mührün sahibinin basabildiği bir balmumu mühür gibi.

## 2. Ne olur
| Kontrol | Cevap | İstisna |
|---|---|---|
| İmza yok ya da yanlış | 401 `INVALID_SIGNATURE`, hiçbir şey kaydedilmez, denetim kaydında `CHANNEL_SIGNATURE_INVALID` | E1 |
| Zaman damgası yok ya da 5 dakikadan eski | 401 `REQUEST_EXPIRED` – kopyalanmış eski bir istek tekrar gönderilemez | E1 |
| Sipariş numarası zaten biliniyor (ör. ağ hatası sonrası tekrar) | **ilk** onayla 200, `duplicate: true`, kopya oluşmaz | E2 |
| Şube kapalı | 409 `BRANCH_CLOSED` | E3 |
| Bilinmeyen ürün | 422 `UNKNOWN_PRODUCT`, hiçbir şey kaydedilmez | – |
| Ürün stokta yok / bu kanalda kapalı | sipariş **kaydedilir**, `warnings: ["OUT_OF_STOCK:DRY-003", "CLOSED_IN_CHANNEL:SNK-001"]`; karar şubenin | E4 |
| Her şey yolunda | 201, durum `PENDING`, her satırın fiyatı = o andaki katalog fiyatı (US-14), *kanaldan geldi* geçmiş satırı, denetim kaydında `ORDER_RECEIVED` | – |

- Aynı ürün bir siparişte iki kez geçerse adetleri toplanıp tek satır olur.
- Aynı anda iki kopya gelirse: veritabanının tekil anahtarı sadece birini içeri alır, diğeri ilkinin onayını alır.
- İmzalar sabit sürede karşılaştırılır; cevap süresi hiçbir ipucu vermez.

## 3. Kendin dene
[`tools/SendChannelOrder.java`](../../tools/SendChannelOrder.java) bir kanal gibi davranır: `.env`'deki anahtarla imzalar ve gönderir.
```powershell
java tools/SendChannelOrder.java HTGO HT-10490 2 DRY-001:2 BAK-003:1 --note "Ring twice"
java tools/SendChannelOrder.java HTGO HT-10491 2 DRY-001:1 --wrong-signature
java tools/SendChannelOrder.java products
java tools/SendChannelOrder.java HTGO next 2 BEV-003:2 HSH-006:1 BEV-006:3 DRY-001:2 --note "…"
```
`products` her ürün kodunu ad, boyut, litre, fiyat ve stokla listeler; sipariş numarası yerine `next` yazınca kanalın sıradaki numarası alınır (şimdiye kadarki en büyük + 1, ör. HT-10524), böylece numaralar hep sıralı kalır. İkisi de yerel veritabanını Docker üzerinden okur.

PostgreSQL'de denendi: yeni sipariş → 201 · aynı sipariş tekrar → 200 `duplicate` · yanlış imza → 401 · stoğu 3 olan yoğurttan 5 adet ve HTGO'da kapalı cips → iki uyarıyla 201 · bilinmeyen ürün → 422 · GK siparişi → 201. Yeni siparişler hemen şubenin *Bekliyor* listesinde görünür ([API 03](03-orders.tr.md)); reddedilenler veritabanında hiçbir yerde yok.

## 4. Testler
- `HmacSignerTest` – 4 test: aynı girdi aynı imza, değişen adet / zaman / anahtar imzayı bozar, eksik imza.
- `ChannelOrderServiceTest` – 9 test: E1 imza ve süre, bilinmeyen kanal, katalog fiyatlı yeni sipariş, E2 bilinen numara, E3 kapalı şube, bilinmeyen ürün, birleşen satırlar ve E4 uyarıları.
- `ChannelOrderControllerTest` – 4 test: giriş token'ı gerekmez, 201 / 200 / 401 / 400.

## 5. 20 litreyi aşan siparişler hemen bölünür
Bir kurye en fazla **20 L** taşır ([PD-08, US-46](../analysis/06-prototype-decisions.tr.md)). Daha büyük bir sipariş **geldiği anda** bölünür; bunu saf [`CourierSplit`](../../backend/src/main/java/com/vetispilot/channel/CourierSplit.java) sınıfı prototiptekiyle aynı adımlarla yapar:

1. parça sayısı = toplam litre ÷ 20, yukarı yuvarlanır;
2. bir ürün satırı tek bir parçada bütün kalır; sadece tek başına 20 L'yi aşan bir satır kurye büyüklüğünde parçalara ayrılır;
3. parçalar büyükten küçüğe, o an en az taşıyan kısma gider; böylece litreler eşit dağılır; sığmayan olursa bir kısım daha eklenir.

Her kısım **aynı kanal numarasıyla** ayrı bir satırdır: 1. kısım (`split_part = 1`), 2., 3. … kısımlar 1. kısma bağlanır (`split_parent_id`). Her kısmın kendi satırları, toplamı ve geçmişi vardır, ayrı toplanır ve kendi kuryesiyle gider. Onay kaç kısım olduğunu söyler (`"parts": 2`); aynı sipariş tekrar gönderilirse yine `duplicate` döner (V2 migration'ının tekil anahtarı 1. kısmı sayar).

Belgedeki örnekle denendi:
```powershell
java tools/SendChannelOrder.java HTGO HT-10510 2 BEV-003:3 HSH-006:1 BEV-006:4 DRY-001:4 SNK-001:2
```
| Kısım | Satırlar | Litre | Toplam |
|---|---|---|---|
| 1 | 3 × 5 L su, 2 × cips | 19,2 L | 9,55 € |
| 2 | tuvalet kâğıdı, 4 × kola, 4 × süt | 17,4 L | 16,71 € |

Panelde iki satır da *(Otomatik bölünmüş sipariş · 1. / 2. kısım)* etiketiyle görünür. Testler: `CourierSplitTest` (5: belgedeki iki örnek, tek başına çok büyük satır, hiçbir şey kaybolmaz, asla 20 L üstü yok) ve `ChannelOrderServiceTest`'te bir durum daha.

## 6. Henüz yok
İndirimli fiyatlar (PD-18) indirim API'siyle gelecek; kanaldan *yolda* / *teslim edildi* mesajları (US-11) aynı imzayı kullanacak.
