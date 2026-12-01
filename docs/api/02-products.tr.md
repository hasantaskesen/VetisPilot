# API 02 – Ürünler ve satış durumu

🇬🇧 [English](02-products.md) · 🇩🇪 [Deutsch](02-products.de.md) · 🇹🇷 **Türkçe**

Giriş yapmış çalışanın şubesindeki ürün listesi ve bir ürünü tek bir kanalda satışa açan ya da kapatan düğme ([US-40, PD-02](../analysis/06-prototype-decisions.tr.md)). Ekranlar: ürün listesi ve satış durumu ([05 – Ekranlar](../analysis/05-screens.tr.md)). Kod: [`backend/src/main/java/com/vetispilot/product`](../../backend/src/main/java/com/vetispilot/product). Giriş: [API 01](01-login.tr.md).

## 1. Uç noktalar
| Metot | Yol | Ne yapar |
|---|---|---|
| GET | `/api/v1/products` | şubenin bütün aktif ürünleri, kategoriye göre sıralı |
| GET | `/api/v1/products?q=süt` | adlarda (EN, DE, TR), markada, SKU'da ve barkodda arama – büyük/küçük harf fark etmez |
| GET | `/api/v1/products?category=DRY` | sadece bir kategori |
| PATCH | `/api/v1/products/{sku}/sale` | gövde `{"channel": "GK", "onSale": false}` – satışı tek bir kanalda kapatır ya da açar |

Bütün uç noktalar giriş token'ı ister. **Şube her zaman token'dan gelir**, istekten değil; böylece kimse başka bir şubeyi göremez ya da değiştiremez.

**Cevaptaki bir ürün**
```json
{"sku": "FRZ-004", "barcode": "2000000000794", "brand": "Frostvale", "category": "FRZ",
 "name": {"en": "Frozen Pizza Margherita", "de": "Tiefkühlpizza Margherita", "tr": "Dondurulmuş Margarita Pizza"},
 "size": {"en": "350 g", "de": "350 g", "tr": "350 g"},
 "price": 2.79, "soldBy": "PIECE", "weightKg": null, "volumeL": 1.20,
 "stock": 46, "bestBefore": "2027-01-08", "daysLeft": 40,
 "onSale": {"HTGO": true, "GK": false}}
```
Cevap üç dili de taşır; panel kullanıcının dilini gösterir.

## 2. Kurallar
| Kural | Cevap |
|---|---|
| Bir ürün, stokta varsa **ve** şube o kanalda kapatmadıysa o kanalda **satıştadır** | kanal başına `onSale` |
| Stoğu olmayan ürün satışa açılamaz | 409 `OUT_OF_STOCK` |
| Bilinmeyen kanal / bilinmeyen SKU | 404 `UNKNOWN_CHANNEL` / `UNKNOWN_PRODUCT` |
| Şubesi olmayan hesap (satıcı, admin) | 403 `NO_BRANCH` – şube seçimi US-21 ile gelecek |
| Token yok | 401 |
| Her açma / kapatma | `audit_log`'a bir satır (`PRODUCT_SALE_OPENED` / `PRODUCT_SALE_CLOSED`, kanal ve şubeyle) |

`daysLeft`, Berlin saatine göre son tüketim tarihine kalan günleri sayar; indirim sayfası (PD-18) bunu *SKT'si yaklaşanlar* için kullanır.

## 3. Öğrenilen ders: Türkçe "I"
Arama önce metni Java'da küçük harfe çeviriyordu. Türkçe ayarlı bir bilgisayarda Java `MILCH`'i `mılch` (noktasız ı) yapıyor, bu yüzden Almanca arama hiçbir şey bulamıyordu. Artık iki tarafı da veritabanı küçük harfe çeviriyor; `gk` gibi kodlar `Locale.ROOT` ile büyük harfe çevriliyor. `MILCH`, `SÜT`, `DİŞ`, barkod ve SKU ile denendi.

## 4. Demo verisi
[`db/demo/V4__demo_products.sql`](../../backend/src/main/resources/db/demo/V4__demo_products.sql), 12 kategoriyi, 12 hayali markayı ve prototipteki 16 ürünü stok, hacim, son tüketim tarihi (verinin yüklendiği günden itibaren sayılır) ve bir kanalda kapalı ürünlerle (GK'da pizza, iki kanalda diş macunu, HTGO'da cips) yükler.

## 5. Testler
- `ProductServiceTest` – 7 test: satışta / kapalı / stok yok, `daysLeft`, stok yokken açmayı reddetme, bilinmeyen kanal ve ürün, denetim kaydı satırı.
- `ProductControllerTest` – 6 test: giriş gerekli, şube token'dan, şubesiz hesapta 403, 409, 400.
- PostgreSQL'de elle denendi: liste (16 ürün), arama, kategori filtresi, GK'da kolayı kapatıp açma, denetim kaydı satırları.

## 6. Panel bu API'yi kullanıyor
Sunucu modunda ([API 01 §6](01-login.tr.md)) panel, girişten hemen sonra ve *Ürün listesi* ya da *Satışa aç / kapat* ekranı her açıldığında `GET /products`'ı yükler. Satırlar panelin kendi ürün tablosuna kopyalanır; böylece siparişler, indirimler ve raporlar gerçek fiyat, stok, hacim ve son tüketim tarihleriyle çalışmaya devam eder. Başlığın yanındaki yeşil *veritabanından* etiketi bunu gösterir.

Satış düğmesi `PATCH /products/{sku}/sale` gönderir ve ekranda **ancak sunucu onay verdikten sonra** değişir; sunucuya ulaşılamazsa düğme olduğu gibi kalır ve değişikliğin kaydedilmediği yazar. Süresi dolan token kullanıcıyı çıkış yaptırır. Demo modunda (GitHub Pages) düğmeler eskisi gibi sadece tarayıcıda çalışır.

Tarayıcıda denendi: GK'da kolayı kapat → `product_channel_status`'ta satır (*değiştiren: Nadia Brenner*) ve denetim kaydında `PRODUCT_SALE_CLOSED` → sayfa yenilendikten sonra hâlâ kapalı → tekrar açıldı.

## SKT'si geçen ürün asla satılmaz
Şubedeki son tüketim tarihi **bugünden önce** olan ürün (Berlin tarihi; o günün kendisi hâlâ satılabilir) asla satılmaz: liste her kanalda `onSale: false` gösterir, satışa açmak 409 `PRODUCT_EXPIRED` döner, bu ürünü içeren imzalı kanal siparişi bütünüyle 422 `PRODUCT_EXPIRED` ile reddedilir, indirimler onu dışarıda bırakır ve veritabanı da böyle bir sipariş satırını reddeder (V11 tetikleyicisi). Panel onu kırmızı *SKT geçti – satılmaz* etiketi ve kilitli düğmeyle gösterir. Testler: `ChannelOrderServiceTest`, `ApiFlowIntegrationTest.aProductPastItsBestBeforeDateIsNeverSold`.
