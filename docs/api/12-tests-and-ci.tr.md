# 12 – Testler ve sürekli entegrasyon (CI)

🇬🇧 [English](12-tests-and-ci.md) · 🇩🇪 [Deutsch](12-tests-and-ci.de.md) · 🇹🇷 **Türkçe**

## 1. İki tür test
| Tür | Sayı | Ne çalışır | Süre |
|---|---|---|---|
| **Birim testleri** | 118 | her seferinde tek bir sınıf; veritabanının yerine sahte bir nesne (Mockito) | birkaç saniye |
| **Entegrasyon testleri** | 8 | **bütün uygulama**, HTTP üzerinden, tek kullanımlık bir Docker konteynerindeki gerçek **PostgreSQL 16**'ya karşı (Testcontainers); Flyway demo verilerle birlikte V1 – V11 bütün migration'ları çalıştırır | yaklaşık 40 sn |

Entegrasyon testleri sahte nesnenin kontrol edemediğini kontrol eder: SQL'in kendisi, veritabanının tetikleyicileri ve kısıtları ("ikinci kilit") ve birkaç uç noktaya yayılan akışlar.

| Test | Akış |
|---|---|
| migration'lar | her migration çalıştı, demo veriler ve iki kanal yerinde |
| giriş | yanlış şifre → 401, token'sız → 401, token'la → 200 |
| imzalı sipariş + indirim | tam yağlı süte −%30 → aynı ürüne ikinci indirim reddedilir → yanlış imza 401 → sipariş 201 → tekrar gönderilir 200 `duplicate` → satır **0,90 €**'yu ve indirimi saklar → durdurmak fiyatı değiştirmez |
| bölünmüş sipariş | 8 × 5,2 L su → **3 kısım** → 1. kısmı iptal etmek üçünü de iptal eder |
| iade | talep → onaydan önce QR reddedilir → onay → kurye yolda / mağazada → tek kullanımlık kod (sadece SHA-256'sı saklanır) → okutuldu → para iadesi → ikinci okutma 404 |
| raporlar ve değerlendirmeler | HTGO 8 değerlendirmeden 4,8; ortalama sepet = ciro ÷ (siparişler − iptaller); bilinmeyen dönem 400 |
| SKT | SKT'si geçmiş ürün: satışta değil, açılamaz, indirime girmez, sipariş 422 ile reddedilir, sipariş satırını tetikleyici reddeder |
| veritabanı kuralları | %80 indirimi CHECK reddeder; iki arama olmadan "müşteriye ulaşılamadı"yı tetikleyici reddeder – ikisi de doğrudan SQL ile, backend olmadan |

Kod: [`backend/src/test/java/com/vetispilot/it`](../../backend/src/test/java/com/vetispilot/it). Testler kendi test anahtarlarını getirir; `.env` gerekmez. Docker yoksa hata sayılmaz, atlanır.

## 2. Çalıştırma
```powershell
cd backend
./mvnw verify
```
Entegrasyon testleri için Docker Desktop açık olmalı. Docker Engine 29 eski API sürümlerini reddettiği için [`docker-java.properties`](../../backend/src/test/resources/docker-java.properties) API 1.44 ile sorar.

## 3. Sürekli entegrasyon (GitHub Actions)
[`.github/workflows/ci.yml`](../../.github/workflows/ci.yml) `main`'e her yüklemede ve her pull request'te `./mvnw -B verify` çalıştırır: Java 21, Maven önbelleği, gerçek veritabanı dahil 126 testin hepsi. Test raporları 7 gün saklanır. README'nin en üstündeki rozet son çalışmanın sonucunu gösterir.
