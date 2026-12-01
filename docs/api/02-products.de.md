# API 02 – Produkte und Verkaufsstatus

🇬🇧 [English](02-products.md) · 🇩🇪 **Deutsch** · 🇹🇷 [Türkçe](02-products.tr.md)

Die Produktliste der Filiale der angemeldeten Person und der Schalter, der ein Produkt in einem Kanal für den Verkauf öffnet oder schließt ([US-40, PD-02](../analysis/06-prototype-decisions.de.md)). Bildschirme: Produktliste und Verkaufsstatus ([05 – Bildschirme](../analysis/05-screens.de.md)). Code: [`backend/src/main/java/com/vetispilot/product`](../../backend/src/main/java/com/vetispilot/product). Anmeldung: [API 01](01-login.de.md).

## 1. Endpunkte
| Methode | Pfad | Was passiert |
|---|---|---|
| GET | `/api/v1/products` | alle aktiven Produkte der Filiale, nach Kategorie sortiert |
| GET | `/api/v1/products?q=milch` | Suche in den Namen (EN, DE, TR), Marke, SKU und Barcode – Groß-/Kleinschreibung egal |
| GET | `/api/v1/products?category=DRY` | nur eine Kategorie |
| PATCH | `/api/v1/products/{sku}/sale` | Body `{"channel": "GK", "onSale": false}` – Verkauf in einem Kanal schließen oder öffnen |

Alle Endpunkte brauchen das Anmelde-Token. Die **Filiale kommt immer aus dem Token**, nie aus der Anfrage – so kann niemand eine andere Filiale lesen oder ändern.

**Ein Produkt in der Antwort**
```json
{"sku": "FRZ-004", "barcode": "2000000000794", "brand": "Frostvale", "category": "FRZ",
 "name": {"en": "Frozen Pizza Margherita", "de": "Tiefkühlpizza Margherita", "tr": "Dondurulmuş Margarita Pizza"},
 "size": {"en": "350 g", "de": "350 g", "tr": "350 g"},
 "price": 2.79, "soldBy": "PIECE", "weightKg": null, "volumeL": 1.20,
 "stock": 46, "bestBefore": "2027-01-08", "daysLeft": 40,
 "onSale": {"HTGO": true, "GK": false}}
```
Die Antwort enthält alle drei Sprachen; das Panel zeigt die Sprache der Person.

## 2. Regeln
| Regel | Antwort |
|---|---|
| Ein Produkt ist in einem Kanal **im Verkauf**, wenn es auf Lager ist **und** die Filiale es dort nicht geschlossen hat | `onSale` pro Kanal |
| Ein Produkt ohne Bestand kann nicht geöffnet werden | 409 `OUT_OF_STOCK` |
| Unbekannter Kanal / unbekannte SKU | 404 `UNKNOWN_CHANNEL` / `UNKNOWN_PRODUCT` |
| Konto ohne Filiale (Händler, Admin) | 403 `NO_BRANCH` – die Filialauswahl kommt mit US-21 |
| Kein Token | 401 |
| Jedes Öffnen / Schließen | Zeile in `audit_log` (`PRODUCT_SALE_OPENED` / `PRODUCT_SALE_CLOSED`, mit Kanal und Filiale) |

`daysLeft` zählt die Tage bis zum MHD in Berliner Zeit; die Rabattseite (PD-18) nutzt das für *MHD läuft bald ab*.

## 3. Gelernt: das türkische „I“
Die Suche hat den Text zuerst in Java kleingeschrieben. Auf einem Computer mit türkischer Spracheinstellung macht Java aus `MILCH` aber `mılch` (ı ohne Punkt) – die deutsche Suche fand nichts. Jetzt schreibt die Datenbank beide Seiten klein, und Codes wie `gk` werden mit `Locale.ROOT` großgeschrieben. Ausprobiert mit `MILCH`, `SÜT`, `DİŞ`, Barcode und SKU.

## 4. Demodaten
[`db/demo/V4__demo_products.sql`](../../backend/src/main/resources/db/demo/V4__demo_products.sql) lädt die 12 Kategorien, 12 erfundene Marken und die 16 Produkte des Prototyps mit Bestand, Volumen, MHD (gezählt ab dem Tag, an dem die Daten geladen werden) und den in einem Kanal geschlossenen Produkten (Pizza bei GK, Zahnpasta in beiden, Chips bei HTGO).

## 5. Tests
- `ProductServiceTest` – 7 Tests: im Verkauf / geschlossen / kein Bestand, `daysLeft`, Ablehnung ohne Bestand, unbekannter Kanal und unbekanntes Produkt, Audit-Zeile.
- `ProductControllerTest` – 6 Tests: Anmeldung nötig, Filiale aus dem Token, 403 ohne Filiale, 409, 400.
- Von Hand mit PostgreSQL ausprobiert: Liste (16 Produkte), Suche, Kategoriefilter, Cola bei GK schließen und öffnen, Audit-Zeilen.

## 6. Das Panel nutzt diese API
Im Server-Modus ([API 01 §6](01-login.de.md)) lädt das Panel `GET /products` direkt nach der Anmeldung und jedes Mal, wenn *Produktliste* oder *Verkauf öffnen / schließen* geöffnet wird. Die Zeilen werden in die Produkttabelle des Panels übernommen – Bestellungen, Rabatte und Berichte arbeiten also mit echten Preisen, Beständen, Volumen und MHD. Ein grünes Schild *aus der Datenbank* neben dem Titel zeigt das.

Ein Verkaufsschalter sendet `PATCH /products/{sku}/sale` und ändert sich auf dem Bildschirm **erst, wenn der Server zugestimmt hat**; ist der Server nicht erreichbar, bleibt der Schalter, wie er war, und eine Meldung sagt, dass nichts gespeichert wurde. Ein abgelaufenes Token meldet ab. Im Demo-Modus (GitHub Pages) wirken die Schalter wie bisher nur im Browser.

Im Browser ausprobiert: Cola bei GK schließen → Zeile in `product_channel_status` (*geändert von Nadia Brenner*) und `PRODUCT_SALE_CLOSED` im Audit-Log → nach dem Neuladen der Seite weiter geschlossen → wieder geöffnet.

## Nach dem MHD nie verkauft
Ein Produkt, dessen MHD in der Filiale **vor heute** liegt (Berliner Datum; der Tag selbst zählt noch), wird nie verkauft: Die Liste zeigt in jedem Kanal `onSale: false`, das Freigeben antwortet mit 409 `PRODUCT_EXPIRED`, eine signierte Kanalbestellung damit wird als Ganzes mit 422 `PRODUCT_EXPIRED` abgelehnt, Rabatte lassen es aus, und auch die Datenbank lehnt eine solche Bestellzeile ab (Trigger V11). Das Panel zeigt es mit dem roten Hinweis *MHD abgelaufen – kein Verkauf* und gesperrtem Schalter. Tests: `ChannelOrderServiceTest`, `ApiFlowIntegrationTest.aProductPastItsBestBeforeDateIsNeverSold`.
