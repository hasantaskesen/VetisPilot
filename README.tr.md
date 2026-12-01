# VetisPilot

🇬🇧 [English](README.md) · 🇩🇪 [Deutsch](README.de.md) · 🇹🇷 **Türkçe**

[![CI](https://github.com/hasantaskesen/VetisPilot/actions/workflows/ci.yml/badge.svg)](https://github.com/hasantaskesen/VetisPilot/actions/workflows/ci.yml)

**Multi-Channel Orders** – iki teslimat kanalından gelen siparişler için tek bir satıcı paneli.

Bir süpermarket şubesi iki (kurgusal) teslimat platformundan, **HTGO Market** ve **GK Market**'ten sipariş alır ve hepsini tek panelden yönetir: siparişi kabul edip toplamak, müşteriyi aramak, büyük siparişleri kuryelere bölmek, iadeleri QR kodla geri almak, indirim başlatmak ve satış raporunu okumak – **İngilizce, Almanca ve Türkçe**.

> ✅ **Sürüm 1.0 – 3 Aralık 2026'da tamamlandı.** Analizden gerçek veritabanlı, test edilmiş bir REST API'ye, her yüklemede otomatik testlere ve tek komutla başlatmaya kadar. Wirtschaftsinformatik stajı için portföy projesi olarak yapıldı.

| Ana sayfa | Satış raporu |
|---|---|
| ![Ana sayfa: kanal başına aktif siparişler, bekleyen iadeler, puanlar ve bugünün rakamları](assets/screenshots/01-home.jpg) | ![Veritabanından haftalık satış raporu](assets/screenshots/02-report-week.jpg) |
| **İndirimler** | **Değerlendirmeler** |
| ![Son tüketim tarihi yaklaşan ürünlere indirim](assets/screenshots/03-discounts.jpg) | ![Yıldız dağılımı ve kriterlerle puanlar](assets/screenshots/04-reviews.jpg) |

*Görseller paneli İngilizce gösteriyor; Almanca ve Türkçe bir tık uzakta.*

**▶️ Canlı demo:** [paneli aç](https://hasantaskesen.github.io/VetisPilot/prototype/panel.html) – giriş: `nadia.brenner@lindenkorb.example` / `Nadia#2026` (tarayıcıda örnek veriler, hiçbir şey kaydedilmez).

## Kendi bilgisayarında çalıştır – tek komut
Sadece [Docker Desktop](https://www.docker.com/products/docker-desktop/) gerekir.
```powershell
git clone https://github.com/hasantaskesen/VetisPilot.git
cd VetisPilot
copy .env.example .env        # sonra .env içine kendi gizli anahtarlarını yaz
docker compose up -d --build
```
**http://localhost:8767/panel.html** adresini aç ve `nadia.brenner@lindenkorb.example` / `Nadia#2026` ile giriş yap. Panel artık gerçek veritabanıyla çalışır (🟢 *sunucuya bağlı*).

| Konteyner | Ne | Adres |
|---|---|---|
| `vetispilot-db` | PostgreSQL 16 | `localhost:5432` |
| `vetispilot-backend` | Spring Boot API (Java 21); tabloları ve demo verileri Flyway kurar | `http://localhost:8080/api/v1` |
| `vetispilot-panel` | panel (nginx) | `http://localhost:8767/panel.html` |

Durdur: `docker compose down` · boş veritabanıyla yeniden başlat: `docker compose down -v`. Bir teslimat platformu gibi kanal siparişi gönder: `java tools/SendChannelOrder.java HTGO next 2 DRY-001:2` ([ayrıntılar](docs/api/04-channel-orders.tr.md)).

## Neler yapabiliyor
| Alan | Sürüm 1.0'da |
|---|---|
| **İki kanaldan siparişler** | HMAC-SHA256 ile imzalı, her sipariş bir kez kaydedilir (idempotent), kanal başına bant ve ses, *gecikti* / *çok gecikti* ile bekleme süresi |
| **Toplama** | kabul et → topla → *hazır*; tutar koruması (ağırlık ±%10, toplam en fazla +%15, eksik ürün sadece kayıtlı arama ve müşteri onayından sonra) |
| **Bölünmüş siparişler** | 20 litreyi aşan sipariş hacme göre 2, 3, 4 … kuryeye bölünür; kısımlar birlikte iptal edilir |
| **İptal** | kurallı nedenler (örn. *müşteriye ulaşılamadı* sadece 2 dakika arayla iki aramadan sonra); kanal *yolda*, *teslim edildi* ya da kendi iptalini bildirir |
| **İadeler** | kanaldan talep → onay / red → kurye mağazaya döner → tek kullanımlık **QR kod** → para iadesi; kısmi iade |
| **Ürünler** | stok, son tüketim tarihi, kanal başına satışta; **SKT geçince asla satılmaz** |
| **İndirimler** | kanal ve süre başına: tümü, bir kategori, seçili ürünler ya da *SKT'si yaklaşanlar*; en fazla %70, ürün başına tek indirim; yeni siparişler indirimli fiyatı saklar |
| **Raporlar** | Berlin saatine göre gün, hafta, ay, yıl; ciro, ortalama sepet, iptaller, iadeler, en çok satanlar |
| **Değerlendirmeler** | ortalama, yıldız dağılımı, servis / lezzet / teslimat |
| **Her yerde** | üç dil, gündüz ve gece modu, telefonda da çalışır |

## Nasıl yapıldı
```mermaid
flowchart LR
    CH["Teslimat kanalları<br/>HTGO · GK<br/>(simülasyon: tools/SendChannelOrder)"] -- "imzalı JSON<br/>HMAC-SHA256" --> API
    P["Panel<br/>HTML · CSS · JavaScript<br/>EN / DE / TR"] -- "REST + JWT" --> API
    C["Kurye<br/>(QR kodu okutur)"] -- "tek kullanımlık kod" --> API
    API["Spring Boot API<br/>Java 21 · 29 uç nokta"] -- "SQL (JdbcTemplate)" --> DB[("PostgreSQL 16<br/>Flyway V1 – V11<br/>tetikleyiciler = 2. kilit")]
```

| Katman | Teknoloji |
|---|---|
| Backend | Java 21, Spring Boot 3.5, Spring Security, `JdbcTemplate` ile düz SQL |
| Veritabanı | PostgreSQL 16, Flyway migration'ları, tetikleyiciler ve CHECK kısıtları |
| Panel | CSS ve JavaScript'li tek bir HTML dosyası, framework yok; sunucu olmadan örnek verilerle |
| Testler | JUnit 5, Mockito, Testcontainers (gerçek PostgreSQL), GitHub Actions |
| Çalıştırma | Docker Compose: veritabanı, API, nginx |

**Kurallar iki kez kontrol edilir:** backend yanlış bir isteği açık bir hata koduyla reddeder, veritabanı da bir tetikleyici ya da kısıtla bir kez daha reddeder – biri doğrudan SQL yazsa bile ("ikinci kilit").

## Kalite
- **126 test** – 118 birim testi ve Docker'daki gerçek PostgreSQL'e karşı HTTP üzerinden 8 uçtan uca test ([ayrıntılar](docs/api/12-tests-and-ci.tr.md))
- **CI:** GitHub'a her yükleme projeyi derler ve bütün testleri çalıştırır (en üstteki rozet)
- her uç nokta üç dilde belgelendi ve gerçek veritabanında elle denendi

## Güvenlik
| Konu | Nasıl |
|---|---|
| Şifreler | BCrypt; 5 yanlış şifreden sonra hesap 15 dakika kilitlenir |
| Giriş | JWT, 8 saat geçerli; şube her zaman token'dan gelir, asla istekten değil |
| Kanallar | zaman + içerik üzerinde HMAC-SHA256 imza, tekrar saldırısına karşı 5 dakikalık pencere, sabit sürede karşılaştırma |
| QR kodlar | rastgele, bir kez gösterilir; sadece SHA-256'sı saklanır; bir kod bir kez çalışır |
| Gizli anahtarlar | sadece `.env`'de (asla Git'te değil); `.env.example` adlarını gösterir |
| İzlenebilirlik | girişler, durum değişiklikleri, aramalar, iadeler ve indirimler için denetim kaydı |
| Ağ | Docker portları sadece `127.0.0.1`'de; CORS sadece panel için |
| Gizlilik | değerlendirmelerde sadece ad + soyadın baş harfi; WhatsApp numaraları maskelenir (DSGVO) |

## Dokümantasyon
- [01 – Kapsam](docs/analysis/01-scope.tr.md)
- [02 – Roller ve Yetkiler](docs/analysis/02-roles-permissions.tr.md)
- [03 – User Story'ler](docs/analysis/03-user-stories.tr.md)
- [04 – Sipariş Süreci](docs/analysis/04-order-process.tr.md)
- [05 – Ekran Listesi](docs/analysis/05-screens.tr.md)
- [06 – Tıklanabilir prototipten çıkan kararlar](docs/analysis/06-prototype-decisions.tr.md)
- [Veritabanı – Veri Modeli (ER)](docs/database/01-er-model.tr.md)
- [API 01 – Giriş](docs/api/01-login.tr.md)
- [API 02 – Ürünler ve satış durumu](docs/api/02-products.tr.md)
- [API 03 – Siparişler (liste, detay, toplamaya başla)](docs/api/03-orders.tr.md)
- [API 04 – Kanaldan gelen imzalı siparişler](docs/api/04-channel-orders.tr.md)
- [API 05 – Tutar korumalı Hazır, müşteri aramaları](docs/api/05-ready-and-calls.tr.md)
- [API 06 – Şubenin iptal etmesi](docs/api/06-cancel.tr.md)
- [API 07 – Kanaldan gelen durum mesajları](docs/api/07-channel-status.tr.md)
- [API 08 – İadeler, QR ile teslim alma ve para iadesi](docs/api/08-returns.tr.md)
- [API 09 – Satış raporu ve ana sayfa rakamları](docs/api/09-reports.tr.md)
- [API 10 – Kanal başına süreli indirimler](docs/api/10-discounts.tr.md)
- [API 11 – Müşteri değerlendirmeleri](docs/api/11-reviews.tr.md)
- [12 – Testler ve sürekli entegrasyon (CI)](docs/api/12-tests-and-ci.tr.md)
- [Panel](prototype/panel.html) (v1.0.1) – üç dilde tek bir HTML dosyası; tarayıcıda örnek verilerle, backend çalışırken gerçek veritabanıyla

## Paneldeki renklerin dili
Renkler her yerde aynı anlama gelir; böylece şube çalışanı bir listeyi tek bakışta anlar – gündüz ve gece modunda.

| Renk | Anlamı | Örnek |
|---|---|---|
| 🔵 Mavi / 🟤 kahverengi | Kanal: **HTGO Market** / **GK Market** (başlıklar, bildirimler, raporlar) | Kanalın renginde yeni sipariş bildirimi |
| 🟢 Yeşil | İyi / şimdi devam edilebilir | Aktif siparişler, satıştaki ürün, *kurye siparişi teslim almak için mağazada*, iade teslim alındı |
| 🟣 Mor | Kurye hareket halinde | *Kurye mağazaya geliyor*, *kurye teslimat adresine gidiyor* |
| 🟠 Turuncu | Yakında dikkat gerekiyor | Sipariş *gecikmede* (6+ dk), *kurye iadeyi mağazaya getiriyor* |
| 🔴 Kırmızı | Hemen harekete geç / engellendi | Sipariş *çok gecikmiş* (12+ dk), bekleyen iadeler, tutar sınırı aşıldı, iptal |
| ⚪ Gri | Henüz mümkün değil | Neden seçilmeden *İptal et*, kapalı anahtar |

## Sonraki sürüm
Panelde tasarlandı ve tıklanabilir, ama henüz sunucuda değil:
- geciken siparişlerde vardiyadaki çalışanlara **WhatsApp hatırlatmaları** (onayla, Betriebsrat)
- **Kullanıcı ve şube yönetimi** – satıcılar, şubeler ve roller için yönetici paneli
- panelin **React** sürümü ve satıcının yüklediği ürün fotoğrafları
- simülatör yerine gerçek kanal bağlantıları

---
*HTGO Market, GK Market ve Lindenkorb bu proje için uydurulmuş kurgusal markalardır. Bütün kişiler ve veriler hayalidir.*
