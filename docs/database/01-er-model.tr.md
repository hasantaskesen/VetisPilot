# 01 – Veri Modeli (ER Modeli)

🇬🇧 [English](01-er-model.md) · 🇩🇪 [Deutsch](01-er-model.de.md) · 🇹🇷 **Türkçe**

Bu belge, VetisPilot'un verilerini PostgreSQL'de nasıl sakladığını anlatır. Analizi ([docs/analysis](../analysis/01-scope.tr.md)) tablolara dönüştürür. Çalıştırılabilir hali, backend'in açılışta çalıştırdığı Flyway migration dosyası [V1__initial_schema.sql](../../backend/src/main/resources/db/migration/V1__initial_schema.sql)'dir.

## 1. Kurallar
| Konu | Kural |
|---|---|
| İsimler | İngilizce, `snake_case`, tablo adları çoğul (`orders`, `order_items`) |
| Birincil anahtar | `id BIGINT GENERATED ALWAYS AS IDENTITY` – yeni satırları veritabanı kendisi numaralar |
| Sabit değer listeleri | `VARCHAR` + `CHECK` (ör. sipariş durumu), okunması ve genişletmesi kolay |
| Para | EUR cinsinden `NUMERIC(10,2)` – kuruşu kuruşuna doğru, asla `FLOAT` değil |
| Zaman | `TIMESTAMPTZ` – UTC olarak saklanır, Europe/Berlin saatiyle gösterilir |
| Çeviriler | Her metin için üç sütun: `name_en`, `name_de`, `name_tr` |
| Kod dili | Tablolar, sütunlar ve SQL yorumları İngilizce; dokümantasyon EN / DE / TR |

## 2. ER diyagramı
Çizgiler ilişkileri gösterir. `||` = tam olarak bir, `o|` = sıfır ya da bir, `o{` = sıfır ya da çok, `|{` = bir ya da çok.

```mermaid
erDiagram
    SELLERS ||--o{ BRANCHES : "sahibidir"
    SELLERS |o--o{ USERS : "kullanıcıları var"
    BRANCHES |o--o{ USERS : "çalışanları var"
    SELLERS ||--o{ PRODUCTS : "satar"
    CATEGORIES ||--o{ PRODUCTS : "gruplar"
    BRANDS ||--o{ PRODUCTS : "markalar"
    BRANCHES ||--o{ BRANCH_STOCK : "stok tutar"
    PRODUCTS ||--o{ BRANCH_STOCK : "stokta bulunur"
    CHANNELS ||--o{ ORDERS : "gönderir"
    BRANCHES ||--o{ ORDERS : "alır"
    ORDERS ||--|{ ORDER_ITEMS : "içerir"
    PRODUCTS ||--o{ ORDER_ITEMS : "sipariş edilir"
    PRODUCTS |o--o{ ORDER_ITEMS : "yerine geçer"
    ORDERS ||--|{ ORDER_STATUS_HISTORY : "geçmişi var"
    USERS |o--o{ ORDER_STATUS_HISTORY : "değiştirir"
    ORDERS ||--o{ CUSTOMER_CALLS : "aramaları var"
    USERS ||--o{ CUSTOMER_CALLS : "yapar"
    ORDERS ||--o{ PICKING_SCANS : "toplanırken okutulur"
    USERS ||--o{ PICKING_SCANS : "okutur"
    CHANNELS |o--o{ USERS : "en son seçen"
    ORDERS ||--o{ RETURNS : "olabilir"
    RETURNS ||--|{ RETURN_ITEMS : "içerir"
    ORDER_ITEMS ||--o{ RETURN_ITEMS : "iade edilir"
    USERS |o--o{ RETURNS : "karar verir"
    USERS |o--o{ AUDIT_LOG : "kaydedilir"

    SELLERS {
        bigint id PK
        string name
        boolean active
    }
    BRANCHES {
        bigint id PK
        bigint seller_id FK
        string name
        string city
        boolean is_open
        decimal bag_fee
    }
    USERS {
        bigint id PK
        string email UK
        string password_hash
        string role
        bigint seller_id FK
        bigint branch_id FK
        string language
        smallint last_channel_id FK
    }
    CHANNELS {
        smallint id PK
        string code UK
        string name
        string primary_color
        string dark_color
        string light_color
    }
    CATEGORIES {
        smallint id PK
        string code UK
        string name_en
        string name_de
        string name_tr
    }
    BRANDS {
        bigint id PK
        string code UK
        string name
        string tagline_en
    }
    PRODUCTS {
        bigint id PK
        bigint seller_id FK
        smallint category_id FK
        bigint brand_id FK
        string sku
        string name_en
        decimal price
        string sold_by
        decimal weight_kg
        string status
    }
    BRANCH_STOCK {
        bigint branch_id PK, FK
        bigint product_id PK, FK
        int quantity
        boolean in_stock
    }
    ORDERS {
        bigint id PK
        smallint channel_id FK
        string external_order_no
        bigint branch_id FK
        string status
        decimal total_amount
        decimal final_amount
        int bag_count
        string cancel_reason
        boolean affects_store_score
    }
    ORDER_ITEMS {
        bigint id PK
        bigint order_id FK
        bigint product_id FK
        int quantity
        decimal unit_price
        string line_status
        int picked_quantity
        decimal picked_weight_kg
        bigint replacement_product_id FK
        int replacement_quantity
        string customer_decision
        decimal final_amount
    }
    ORDER_STATUS_HISTORY {
        bigint id PK
        bigint order_id FK
        string from_status
        string to_status
        string source
        bigint user_id FK
        timestamp changed_at
    }
    RETURNS {
        bigint id PK
        bigint order_id FK
        string status
        decimal refund_amount
        bigint decided_by FK
    }
    RETURN_ITEMS {
        bigint id PK
        bigint return_id FK
        bigint order_item_id FK
        int quantity
    }
    CUSTOMER_CALLS {
        bigint id PK
        bigint order_id FK
        bigint order_item_id FK
        string purpose
        string result
        string customer_answer
        bigint called_by FK
        timestamp called_at
    }
    PICKING_SCANS {
        bigint id PK
        bigint order_id FK
        bigint order_item_id FK
        string method
        string scanned_code
        string result
        bigint user_id FK
        timestamp scanned_at
    }
    AUDIT_LOG {
        bigint id PK
        timestamp occurred_at
        bigint user_id FK
        string action
        string entity_type
        json old_value
        json new_value
    }
```

## 3. Tablolar
| Tablo | Bir satır neyi temsil eder | Önemli kurallar | Story'ler |
|---|---|---|---|
| `sellers` | Bir işletme (satıcı) | – | US-24 |
| `branches` | Bir satıcının bir şubesi | `is_open = false` → kanallar ret cevabı alır; poşet başına `bag_fee` (varsayılan €0,25) | US-21, US-33 |
| `users` | Bir giriş hesabı | E-posta benzersiz; sadece BCrypt hash'i saklanır; `seller_id` / `branch_id` alanlarından hangisinin dolu olacağını rol belirler (`users_role_scope` kontrolü); `last_channel_id` en son seçilen kanalı hatırlar | US-01 – US-04, US-22, US-23, US-39 |
| `channels` | Bir teslimat kanalı (HTGO, GK) | HMAC gizli anahtarı veritabanında **değil**, `.env` dosyasında durur; renkler kanal seçildikten sonra panelin temasını belirler | US-05, US-39 |
| `categories` | Bir ürün kategorisi, EN / DE / TR adlarıyla | `code` = SKU'nun ortadaki kısmı (`VP-DRY-001`) | US-17 |
| `brands` | Bir (kurgusal) marka | Marka isimleri asla çevrilmez | – |
| `products` | Satıcının kataloğundaki bir ürün | Fiyat > 0; `sku` satıcı başına benzersiz; sipariş edildiyse asla silinmez, sadece `ARCHIVED` olur; `sold_by` = PIECE ya da WEIGHT, tartılı ürünlerin `weight_kg` değeri vardır (`products_weight` kontrolü) | US-13 – US-15, US-32 |
| `branch_stock` | Bir ürünün bir şubedeki stoğu | Bileşik anahtar (şube, ürün); miktar 0 ⇒ stokta yok (`stock_zero_means_out` kontrolü) | US-16 |
| `orders` | Bir kanaldan gelen bir sipariş | (kanal, kanalın sipariş no.) çifti benzersiz; iptal edilen siparişte *kim* ve *neden* her zaman dolu (`orders_cancel_info` kontrolü); `total_amount` = sipariş edildiği haliyle, `final_amount` = toplamadan sonra, *Hazır*'dan itibaren poşetlerle birlikte dolar (`orders_final_amount` kontrolü); `affects_store_score` sipariş iptal edilince bir trigger tarafından doldurulur (kural R6) | US-05 – US-12, US-33, US-36 |
| `order_items` | Siparişteki bir ürün satırı | `unit_price` sipariş anındaki fiyatın kopyasıdır; toplama sonucu: `line_status` OPEN / PICKED / REPLACED / REMOVED, gerçek ağırlık, sadece müşteri onayıyla yeni ürün (`items_replacement` kontrolü), çıkarılan satır €0; `picked_quantity` her satırda sayılır ve `line_status` ile uyumlu olmalıdır (`items_quantity_status` kontrolü); eksik kalan adet için müşterinin kararı gerekir | US-08, US-14, US-31, US-32, US-34 |
| `order_status_history` | Bir durum değişikliği | `source` = USER / CHANNEL / SYSTEM; `user_id` sadece değişikliği bir kullanıcı yaptıysa dolu | US-08, G2 |
| `customer_calls` | Müşteriye yapılan bir arama denemesi | Sonuç NO_ANSWER ya da REACHED; ulaşıldıysa müşterinin cevabı zorunludur (`calls_answer_when_reached` kontrolü). Ürün çıkarma ve iptallerin kanıtı | US-35 |
| `picking_scans` | Toplama sırasında bir barkod okutma ya da bir elle sayım | `method` SCAN ya da MANUAL; MANUAL kayıt her zaman bir satırı sayar; yanlış okutmalar (siparişte yok, bilinmiyor) da kaydedilir | US-37, US-38 |
| `returns` | Bir iade talebi | Ret için sebep zorunlu | US-18, US-19 |
| `return_items` | İade edilen bir ürün satırı | Orijinal sipariş satırını gösterir | US-18 |
| `audit_log` | Kayda geçen bir değişiklik | Satırlar sadece eklenebilir; `UPDATE` / `DELETE` bir trigger ile engellenir | US-25, R4 |

## 4. Tasarım kararları
| # | Karar | Neden | Kaynak |
|---|---|---|---|
| D1 | Stok ayrı bir tabloda, `branch_stock`'ta durur (her şube ve ürün için bir satır) | Katalog satıcıya ait, ama stok şubeden şubeye farklı | A2, US-16 |
| D2 | `order_items.unit_price` fiyatın bir kopyasını saklar | Fiyat yarın değişirse bugünün siparişleri ve raporları değişmemeli | US-14 |
| D3 | `orders` tablosunda `UNIQUE (channel_id, external_order_no)` | Kanal, ağ hatasından sonra aynı siparişi iki kez gönderebilir – kopyayı veritabanının kendisi reddeder (*idempotency*) | US-05, E2 |
| D4 | Durum değişiklikleri bir olay günlüğü olarak saklanır (`order_status_history`) | Ekrandaki durum geçmişini **ve** tüm ölçülen süreleri (tepki, hazırlama, teslimat) ek sütun olmadan verir | US-08, G2 |
| D5 | Önemli hiçbir şey silinmez: ürünler arşivlenir, siparişler iptal edilir | Eski siparişler, raporlar ve denetim izi doğru kalır | US-15, R3 |
| D6 | Çeviriler `_en / _de / _tr` sütunları olarak | Tam olarak üç sabit dil var – basit sorgular, ek join yok. Dördüncü bir dil yeni sütunlar gerektirir (bilinçli bir taviz) | A7, US-03 |
| D7 | Rol kuralını veritabanı uygular (check constraint) | Şubesi olan bir admin ya da şubesiz bir çalışan imkânsızdır – kodda bir hata olsa bile | 02 – Roller |
| D8 | `audit_log` sadece eklenebilir (trigger) | Düzenlenebilen bir denetim izi değersizdir | R4, US-25 |
| D9 | Veritabanında gizli bilgi yok: şifreler sadece BCrypt hash'i olarak, kanal anahtarları `.env`'de | Çalınan bir veritabanı kopyası ne şifreleri ne de anahtarları ele verir | Güvenlik |
| D10 | Para `NUMERIC`, zaman `TIMESTAMPTZ` | `FLOAT` yuvarlama hatası yapar (0,1 + 0,2 ≠ 0,3); saat dilimleri ve yaz saati doğru işlenir | Raporlar |
| D11 | Her siparişte iki tutar: `total_amount` (sipariş edilen) ve `final_amount` (toplamadan sonra) | Kanal son tutarı tahsil eder; raporlar ürün değişimi, ağırlık ve poşetlerin ciroyu ne kadar değiştirdiğini gösterebilir | A8 – A10, US-31 – US-33 |
| D12 | Ürün değişimi yeni bir satır yerine orijinal satırda tutulur (`replacement_product_id`) | Müşterinin ne sipariş ettiği ve ne aldığı her zaman bellidir – "ürün değişim oranı" raporunun temeli | US-31 |
| D13 | Müşteriyle yapılan her arama `customer_calls` tablosunda bir satırdır | Arama kaydı, bir ürünün neden çıkarıldığını ya da bir siparişin neden iptal edildiğini kanıtlar; o olmadan şube iptal edemez | A11, US-35, R6 |
| D14 | İptal koruması, `affects_store_score` alanını da dolduran bir veritabanı trigger'ıdır | Mağaza ekranda başka bir sebep seçerek kötü puandan kaçamaz – kararı kayıtlı aramalara bakarak veritabanı verir | A11, US-36 |
| D15 | Her okutma ve her elle sayım `picking_scans` tablosunda bir satırdır | Elle sayım serbesttir ama asla görünmez değildir; toplama kalitesi raporu bunları şube ve çalışan bazında sayar | A13, US-37, US-38 |
| D16 | Kanal renkleri `channels` tablosunda, son seçim `users.last_channel_id` alanında durur | Yeni bir kanal ya da yeni renkler kod değişikliği gerektirmez; panel kullanıcının en son çalıştığı kanalda açılır | US-39 |

Veritabanının tek başına kontrol edemediği kurallar (ör. bir çalışanın şubesinin aynı satıcıya ait olması ya da hangi durum geçişlerine izin verildiği) backend'de uygulanır; bkz. [04 – Sipariş Süreci](../analysis/04-order-process.tr.md).

## 5. Veritabanını yerelde çalıştırma
```powershell
copy .env.example .env      # bir kez; sonra .env içinde kendi şifreni belirle
docker compose up -d        # PostgreSQL'i başlatır (boş veritabanı)
# sonra backend'i başlat (IntelliJ ya da cd backend && ./mvnw spring-boot:run): tabloları Flyway oluşturur
docker compose down -v      # veritabanını tamamen siler (sıfırdan başlamak için)
```

## 6. V2 – prototipten gelen değişiklikler
Tıklanabilir prototipin (v1.0.1) testi yeni kurallar getirdi. Bunlar ikinci Flyway migration'ı [`V2__prototype_decisions.sql`](../../backend/src/main/resources/db/migration/V2__prototype_decisions.sql) içinde; `V1` bir kez çalıştıktan sonra asla değiştirilmez. Arka plan: [06 – Prototip kararları](../analysis/06-prototype-decisions.tr.md).

| Değişiklik | Kural | Karar |
|---|---|---|
| `products.volume_l` | bir kurye en fazla 20 L taşır | PD-08 |
| `branch_stock.best_before` | **bir** şubedeki malın son tüketim tarihi | PD-18 |
| yeni `product_channel_status (branch_id, product_id, channel_id, on_sale)` | şube ve kanal bazında satış açık / kapalı; satır yoksa açık | PD-02 |
| `orders.split_parent_id`, `orders.split_part` | bölünen sipariş: 1. kısım asıl satırdır, 2., 3. … kısımlar ona bağlanır ve kanal numarasını korur; raporlar sadece üst satırı olmayanları sayar | PD-08 |
| tekil indeks `(channel_id, external_order_no, split_part)` | V1'deki tekil anahtarın yerine geçer; bölünen siparişlerde de aynı sipariş iki kez kaydedilemez | E2, PD-08 |
| `orders.customer_ok_at`, `customer_ok_by` | büyük düşüş ya da eksik satırda "müşteri bilgilendirildi ve onayladı" tiki | PD-07 |
| `orders_cancel_guard` trigger'ının yeni sürümü + `orders_branch_reasons` kontrolü | *şube çok yoğun* aramasız; *müşteriye ulaşılamadı* en az 2 dk arayla 2 cevapsız arama; *ürün stokta yok* 2 arama ya da onay; *yanlış adres* ve *müşteri iptal etti* sadece kanaldan | PD-09 |
| `returns.reason_code`, `returns.refunded_at` | iade nedeni; para iadesi sadece onaylanmış iadede | PD-12, PD-13 |
| yeni `return_handovers` + `return_handover_steps` trigger'ı | kurye adımları ASSIGNING → ON_WAY → AT_STORE → QR_CREATED → RECEIVED ya da nedenli REJECTED; QR sadece kurye mağazadayken; tek kullanımlık kodun kendisi değil SHA-256'sı saklanır | PD-11 |
| `users.phone`, `whatsapp_opt_in`, `whatsapp_opt_in_at` + yeni `notification_log` | WhatsApp sadece çalışanın izniyle (KVKK/DSGVO) | PD-05 |
| yeni `reviews` | servis, lezzet, teslimat için 1 – 5 yıldız | PD-14 |
| yeni `discounts`, `discount_products`, `order_items.discount_id` | kanal bazında süreli indirimler, en fazla %70; sipariş satırı fiyatını hangi indirimin verdiğini saklar | PD-18 |
| **V6:** `orders_cancel_guard`'ın yeni sürümü | bölünmüş siparişin **bütün kısımlarının** aramaları birlikte sayılır, böylece kısımlar birlikte iptal edilebilir ([`V6__cancel_split_order_together.sql`](../../backend/src/main/resources/db/migration/V6__cancel_split_order_together.sql)) | PD-08, PD-09 |
| **V8:** `discount_products_one_running` tetikleyicisi | bir ürün şube ve kanal başına sadece **bir çalışan indirimde** olabilir ([`V8__one_running_discount_per_product.sql`](../../backend/src/main/resources/db/migration/V8__one_running_discount_per_product.sql)) |
| **V9:** `reviews.customer_name` | kanalın gösterdiği ad, sadece ad + soyadın baş harfi (KVKK/DSGVO) ([`V9__review_customer_name.sql`](../../backend/src/main/resources/db/migration/V9__review_customer_name.sql)) |
| **V11:** `order_items_not_expired` tetikleyicisi | **SKT'si geçmiş** ürün hiçbir yeni sipariş satırına giremez ([`V11__never_sell_expired.sql`](../../backend/src/main/resources/db/migration/V11__never_sell_expired.sql)) |

Bütün kurallar geri alınan bir transaction içinde deneme verisiyle test edildi (ör. iptal için tek arama yetmez, kurye yoldayken QR reddedilir, %80 indirim reddedilir).
