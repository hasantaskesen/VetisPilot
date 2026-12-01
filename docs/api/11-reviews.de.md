# API 11 – Kundenbewertungen

🇬🇧 [English](11-reviews.md) · 🇩🇪 **Deutsch** · 🇹🇷 [Türkçe](11-reviews.tr.md)

Kunden bewerten nach der Lieferung in der Kanal-App: 1 – 5 Sterne für **Service, Geschmack und Lieferung**. Das Panel liest sie nur ([US-51](../analysis/03-user-stories.de.md)). Code: [`backend/src/main/java/com/vetispilot/review`](../../backend/src/main/java/com/vetispilot/review).

## 1. Endpunkt
| Methode und Pfad | Was passiert |
|---|---|
| `GET /api/v1/reviews?channel=HTGO` | Durchschnitt, Sterneverteilung, die drei Kriterien und die 20 neuesten Bewertungen der Filiale |

Braucht eine Anmeldung; die Filiale kommt aus dem Token. Unbekannter Kanal → 404 · ohne Anmeldung → 401.

```json
{"channel":"GK","count":7,"average":4.4,"distribution":[4,2,1,0,0],
 "criteria":{"service":4.4,"taste":4.6,"delivery":4.1},
 "latest":[{"orderNo":"GK-55110","customerName":"Mia H.","service":3,"taste":4,"delivery":2,"overall":3.0,
            "comment":"Delivery took almost an hour.","createdAt":"2026-11-29T19:49:50Z"}, …]}
```

## 2. Berechnung
| Zahl | Definition |
|---|---|
| `overall` einer Bewertung | Durchschnitt ihrer drei Kriterien, eine Nachkommastelle (5, 5, 4 → 4,7) |
| `average` | Durchschnitt der Gesamtsterne aller Bewertungen |
| `distribution` | Anzahl Bewertungen mit 5, 4, 3, 2, 1 Sternen – jede unter ihren **gerundeten** Gesamtsternen |
| `criteria` | Durchschnitt pro Kriterium |

Datenschutz: Vom Kanal kommen nur Vorname und Initiale (`customer_name`, Migration V9). Der Text bleibt in der Sprache, in der der Kunde ihn geschrieben hat.

## 3. Demodaten und Tests
[`V10__demo_reviews.sql`](../../backend/src/main/resources/db/demo/V10__demo_reviews.sql) legt 14 zugestellte Bestellungen der letzten drei Wochen an (auch die Berichte zeigen sie) und 15 Bewertungen auf Deutsch, Englisch und Türkisch. `ReviewServiceTest` prüft die Gesamtsterne; mit PostgreSQL ausprobiert: HTGO 4,8 aus 8 Bewertungen, GK 4,4 aus 7, 404 und 401.

## 4. Im Panel
Im Server-Modus nutzen die Sterne auf der Startseite und der Bildschirm *Bewertungen* diese API; eine Bewertung ohne Text zeigt nur die Sterne. Im Demo-Modus behält das Panel seine Beispielbewertungen.
