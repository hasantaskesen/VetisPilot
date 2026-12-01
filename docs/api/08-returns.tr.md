# API 08 – İadeler, QR ile teslim alma ve para iadesi

🇬🇧 [English](08-returns.md) · 🇩🇪 [Deutsch](08-returns.de.md) · 🇹🇷 **Türkçe**

Müşterinin iade talebinden paranın kartına dönmesine kadar bir iade ([US-18, US-19, US-47 – US-49](../analysis/03-user-stories.tr.md), [PD-10 – PD-13](../analysis/06-prototype-decisions.tr.md)). Kod: [`backend/src/main/java/com/vetispilot/returns`](../../backend/src/main/java/com/vetispilot/returns).

## 1. Akış
```mermaid
flowchart LR
    A(["Kanal: iade talebi<br/>(imzalı)"]) --> B{"Şube karar verir"}
    B -->|red + neden| R(["REJECTED"])
    B -->|onay| C["Kurye: ASSIGNING → ON_WAY → AT_STORE<br/>(kanaldan imzalı mesajlar)"]
    C --> D["Şube her ürünü işaretler<br/>→ tek kullanımlık QR kod"]
    C -->|"kırık, farklı, eksik"| X(["Teslim alma REJECTED<br/>QR yok, para iadesi yok"])
    D --> E["Kurye kodu okutur<br/>(girişsiz)"]
    E --> F(["RECEIVED → para iadesi"])
```

## 2. Uç noktalar
| Kim | Metot ve yol | Ne yapar |
|---|---|---|
| Kanal (imzalı) | `POST /api/v1/channels/{code}/returns` | iade talebi: `returnNo`, `orderNo`, `part`, `items`, `reasonCode`, `customerReason` |
| Kanal (imzalı) | `POST /api/v1/channels/{code}/return-status` | kurye `ON_WAY` / `AT_STORE`, `courierName` ile |
| Şube (girişli) | `GET /api/v1/returns?channel=&status=` | satırlar, iade tutarı ve teslim almayla liste; bekleyenler önce |
| Şube | `POST /api/v1/returns/{id}/approve` · `/reject {"reason"}` | karar (US-19); red neden ister |
| Şube | `POST /api/v1/returns/{id}/qr {"allChecked": true}` | tek kullanımlık QR kod, sadece kurye **mağazadayken** |
| Şube | `POST /api/v1/returns/{id}/refuse {"reason"}` | mal kırık / farklı / eksik: QR yok, para iadesi yok |
| Kurye (girişsiz) | `POST /api/v1/handover/preview` · `/confirm {"token"}` | kod neye ait · okutuldu: teslim alındı ve para iadesi yapıldı |

## 3. Kurallar
| Kural | Uyulmazsa cevap |
|---|---|
| sadece **teslim edilmiş** sipariş (ya da kısım) iade edilebilir | 409 `ORDER_NOT_DELIVERED` |
| teslim edilenden ve önceden iade edilmemişten fazlası asla (kısmi iade, US-47) | 422 `TOO_MANY` / `NOT_IN_ORDER` |
| aynı talep iki kez | 200 `duplicate: true`, kopya yok |
| iade tutarı = iade edilen adet × **sipariş satırındaki fiyat** (US-14) | – |
| kurye adımları sadece sırayla: ASSIGNING → ON_WAY → AT_STORE (V2 tetikleyicisi) | 409 `WRONG_STATUS` |
| QR sadece kurye mağazadayken **ve** her ürün işaretliyse | 409 `COURIER_NOT_AT_STORE`, 422 `ITEMS_NOT_CHECKED` |
| kod rastgeledir (18 bayt), **bir kez** gösterilir; sadece SHA-256'sı saklanır | – |
| bir kod **bir kez** çalışır | 404 `INVALID_CODE` |
| teslim almada red neden ister, sadece mağazada | 400 / 409 |

Her adım denetim kaydına yazılır (`RETURN_REQUESTED`, `RETURN_APPROVED`, `RETURN_QR_CREATED`, `RETURN_RECEIVED`, `RETURN_REFUNDED`, `RETURN_HANDOVER_REFUSED` …).

## 4. Kendin dene
```powershell
java tools/SendChannelOrder.java return HTGO R-501 HT-10483 - DAMAGED "Bottle burst" DRY-002:1
java tools/SendChannelOrder.java return-status HTGO R-501 ON_WAY --courier "Emre K."
java tools/SendChannelOrder.java return-status HTGO R-501 AT_STORE
java tools/SendChannelOrder.java courier <QR cevabındaki kod>
```
PostgreSQL'de denendi: talep → 201, tekrar → 200 `duplicate` · 1 teslim edilmiş kahveden 5 tane → 422 · sipariş hâlâ *Hazır* → 409 · onay → teslim alma *ASSIGNING* · erken QR → 409 · kurye yolda, mağazada · işaretsiz QR → 422 · QR → 24 karakterlik kod · kurye okutuyor → *RECEIVED*, para iadesi zamanı yazıldı · tekrar okutuluyor → 404 · R-408 mağazada reddedildi (*iki şişe de açık*) → para iadesi yok. Demo iadeler: [`db/demo/V7__demo_returns.sql`](../../backend/src/main/resources/db/demo/V7__demo_returns.sql).

## 5. Testler
`ReturnServiceTest` – 11 test: kararlar, QR kuralları, rastgele kod ve saklanan özet, red, tek seferlik okutma, sadece teslim edilmiş, kısmi iade sınırları, kurye adımları.

## 6. Panelde
Sunucu modunda *İadeler* ve *İade teslim alma* ekranları bu API'yi kullanır: sunucudaki iadeler örneklerin yerini alır; *Onayla* / *Reddet* (nedenle) ve *teslimde reddet* sunucuya kaydedilir; kuryenin nerede olduğunu kanal bildirir (demo düğmesinin yerinde bir not var); *QR oluştur* sunucunun tek kullanımlık kodunu gösterir. QR kod kurye sayfasını `panel.html#courier=<kod>` açar: sayfa kodun hangi iadeye ait olduğunu sunucuya sorar ve onaylar – ikinci okutmada *kod geçersiz* çıkar. Kurye başka bir cihazda okutursa şube 5 saniye içinde bir bant görür.

Tarayıcıda denendi: R-305 onaylandı → kanal *yolda*, *mağazada* → ürün işaretlendi → QR → panelde okutuldu → bant, 0,49 € para iadesi · R-296: QR oluşturuldu, kurye sayfası ikinci sekmede → onaylandı → tekrar açıldı → *geçersiz* · R-415 nedenle reddedildi.
