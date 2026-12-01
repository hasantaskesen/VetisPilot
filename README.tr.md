# VetisPilot

🇬🇧 [English](README.md) · 🇩🇪 [Deutsch](README.de.md) · 🇹🇷 **Türkçe**

[![CI](https://github.com/hasantaskesen/VetisPilot/actions/workflows/ci.yml/badge.svg)](https://github.com/hasantaskesen/VetisPilot/actions/workflows/ci.yml)

**Multi-Channel Orders** – iki teslimat kanalından gelen siparişler için tek bir satıcı paneli.

VetisPilot çok kanallı bir sipariş yönetim sistemidir. Bir market ya da restoran, iki (kurgusal) teslimat platformundan, **HTGO Market** ve **GK Market**'ten sipariş alır ve hepsini tek panelden yönetir: siparişler, ürünler, şubeler, iadeler ve satış raporları.

> 🚧 Geliştirme sürüyor – analiz tamamlandı, tıklanabilir prototip **v1.0.1** denendi, veritabanı tasarlandı; şu an **backend** yazılıyor (giriş ve ürün API'si hazır).

**▶️ Canlı demo:** [tıklanabilir paneli aç](https://hasantaskesen.github.io/VetisPilot/prototype/panel.html) – giriş: `nadia.brenner@lindenkorb.example` / `Nadia#2026` (örnek veriler, hiçbir şey kaydedilmez).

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

## Planlanan özellikler
- **Dashboard:** günlük ciro, aktif siparişler, bekleyen iadeler
- **Siparişler:** kanala göre filtre (HTGO / GK), durum akışı: Bekliyor → Toplanıyor → Hazır → Yolda → Teslim edildi (iptal / iade dahil)
- **Ürünler:** ekle, düzenle, sil, fiyat, fotoğraf, stokta var / yok
- **Şubeler ve kullanıcı profili**
- **Raporlar:** HTGO satış raporu, GK satış raporu, ürün raporu
- **Admin paneli:** satıcıları, şubeleri ve kullanıcıları yönetir
- **Roller:** Admin, Satıcı, Şube çalışanı
- **Diller:** arayüz İngilizce, Almanca ve Türkçe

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
- [Panelin tıklanabilir prototipi](prototype/panel.html) (v1.0.1) – giriş, uyarılı ve bölünebilen siparişler, tutar korumalı toplama, ürünler ve satış durumu, QR ile iade teslim alma, raporlar, değerlendirmeler, gündüz / gece modu (örnek veriler; dosyayı tarayıcıda aç)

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

## Teknoloji
| Katman | Teknoloji |
|---|---|
| Backend | Java, Spring Boot (REST API) |
| Veritabanı | PostgreSQL (Docker) |
| Frontend | React |
| Kanal simülatörü | Gerçekçi siparişler gönderen küçük, ayrı bir servis |
| Altyapı | Docker Compose |

## Yol haritası
1. Analiz – kapsam, roller, user story'ler, sipariş süreci, ekran listesi
2. Veritabanı tasarımı – ER diyagramı, Docker'da PostgreSQL
3. Backend – giriş, ürünler, şubeler, siparişler, iadeler
4. Kanal simülatörü – HTGO ve GK sipariş üreticisi
5. Frontend – giriş, dashboard, siparişler, ürünler, raporlar
6. Raporlar ve admin paneli
7. Toparlama – Docker Compose, ekran görüntüleri, mimari, güvenlik

## Güvenlik
Planlanan: BCrypt ile şifre hash'leme, JWT ile giriş, rol bazlı erişim, HMAC imzalı kanal siparişleri, girdi doğrulama, giriş denemesi sınırı, gizli bilgiler `.env` dosyasında, audit log. Ayrıntılar eklenecek.

---
*HTGO Market ve GK Market bu proje için oluşturulmuş kurgusal markalardır.*
