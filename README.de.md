# VetisPilot

🇬🇧 [English](README.md) · 🇩🇪 **Deutsch** · 🇹🇷 [Türkçe](README.tr.md)

[![CI](https://github.com/hasantaskesen/VetisPilot/actions/workflows/ci.yml/badge.svg)](https://github.com/hasantaskesen/VetisPilot/actions/workflows/ci.yml)

**Multi-Channel Orders** – ein Verkäufer-Panel für Bestellungen aus zwei Lieferkanälen.

Eine Supermarkt-Filiale bekommt Bestellungen von zwei (fiktiven) Lieferplattformen, **HTGO Market** und **GK Market**, und bearbeitet alle in einem Panel: Bestellungen annehmen und kommissionieren, den Kunden anrufen, große Bestellungen auf Kuriere aufteilen, Retouren per QR-Code zurücknehmen, Rabatte starten und den Verkaufsbericht lesen – auf **Englisch, Deutsch und Türkisch**.

> ✅ **Version 1.0 – fertig am 3. Dezember 2026.** Von der Analyse bis zur getesteten REST-API mit echter Datenbank, automatischen Tests bei jedem Push und Start mit einem Befehl. Entstanden als Portfolio-Projekt für ein Praktikum in Wirtschaftsinformatik.

| Startseite | Verkaufsbericht |
|---|---|
| ![Startseite: offene Bestellungen, offene Retouren, Bewertungen und die Zahlen von heute pro Kanal](assets/screenshots/01-home.jpg) | ![Wöchentlicher Verkaufsbericht aus der Datenbank](assets/screenshots/02-report-week.jpg) |
| **Rabatte** | **Bewertungen** |
| ![Rabatt für Produkte kurz vor dem Mindesthaltbarkeitsdatum](assets/screenshots/03-discounts.jpg) | ![Bewertungen mit Sterneverteilung und Kriterien](assets/screenshots/04-reviews.jpg) |

*Die Bilder zeigen das Panel auf Englisch; Deutsch und Türkisch sind einen Klick entfernt.*

**▶️ Live-Demo:** [Panel öffnen](https://hasantaskesen.github.io/VetisPilot/prototype/panel.html) – Anmeldung mit `nadia.brenner@lindenkorb.example` / `Nadia#2026` (Beispieldaten im Browser, nichts wird gespeichert).

## Auf dem eigenen Rechner starten – ein Befehl
Braucht nur [Docker Desktop](https://www.docker.com/products/docker-desktop/).
```powershell
git clone https://github.com/hasantaskesen/VetisPilot.git
cd VetisPilot
copy .env.example .env        # danach eigene Geheimnisse in .env eintragen
docker compose up -d --build
```
**http://localhost:8767/panel.html** öffnen und mit `nadia.brenner@lindenkorb.example` / `Nadia#2026` anmelden. Das Panel arbeitet jetzt mit der echten Datenbank (🟢 *mit dem Server verbunden*).

| Container | Was | Adresse |
|---|---|---|
| `vetispilot-db` | PostgreSQL 16 | `localhost:5432` |
| `vetispilot-backend` | Spring-Boot-API (Java 21); Flyway legt Tabellen und Demodaten an | `http://localhost:8080/api/v1` |
| `vetispilot-panel` | das Panel (nginx) | `http://localhost:8767/panel.html` |

Beenden: `docker compose down` · mit leerer Datenbank neu starten: `docker compose down -v`. Eine Kanalbestellung wie eine Lieferplattform senden: `java tools/SendChannelOrder.java HTGO next 2 DRY-001:2` ([Details](docs/api/04-channel-orders.de.md)).

## Was es kann
| Bereich | In Version 1.0 |
|---|---|
| **Bestellungen aus zwei Kanälen** | mit HMAC-SHA256 signiert, jede Bestellung nur einmal gespeichert (idempotent), Banner und Ton pro Kanal, Wartezeit mit *spät* / *sehr spät* |
| **Kommissionieren** | annehmen → kommissionieren → *fertig*; Betragsschutz (Gewicht ±10 %, Summe höchstens +15 %, fehlende Artikel nur nach protokolliertem Anruf und Zustimmung des Kunden) |
| **Geteilte Bestellungen** | eine Bestellung über 20 Liter wird nach Volumen auf 2, 3, 4 … Kuriere verteilt; die Teile werden zusammen storniert |
| **Stornierung** | Gründe mit Regeln (z. B. *Kunde nicht erreichbar* erst nach zwei Anrufen im Abstand von 2 Minuten); der Kanal meldet *unterwegs*, *zugestellt* oder seine eigene Stornierung |
| **Retouren** | Anfrage vom Kanal → genehmigen / ablehnen → Kurier zurück in der Filiale → Einmal-**QR-Code** → Erstattung; Teilretouren |
| **Produkte** | Bestand, Mindesthaltbarkeitsdatum, im Verkauf pro Kanal; **nach dem MHD nie verkauft** |
| **Rabatte** | pro Kanal und Zeit: alle, eine Kategorie, ausgewählte Produkte oder *MHD bald*; höchstens 70 %, ein Rabatt pro Produkt; neue Bestellungen behalten den Rabattpreis |
| **Berichte** | Tag, Woche, Monat, Jahr in Berliner Zeit; Umsatz, Durchschnittskorb, Stornos, Retouren, Bestseller |
| **Bewertungen** | Durchschnitt, Sterneverteilung, Service / Geschmack / Lieferung |
| **Überall** | drei Sprachen, Tag- und Nachtmodus, funktioniert auf dem Handy |

## Wie es gebaut ist
```mermaid
flowchart LR
    CH["Lieferkanäle<br/>HTGO · GK<br/>(simuliert: tools/SendChannelOrder)"] -- "signiertes JSON<br/>HMAC-SHA256" --> API
    P["Panel<br/>HTML · CSS · JavaScript<br/>EN / DE / TR"] -- "REST + JWT" --> API
    C["Kurier<br/>(scannt den QR-Code)"] -- "Einmalcode" --> API
    API["Spring-Boot-API<br/>Java 21 · 29 Endpunkte"] -- "SQL (JdbcTemplate)" --> DB[("PostgreSQL 16<br/>Flyway V1 – V11<br/>Trigger = 2. Schloss")]
```

| Schicht | Technologie |
|---|---|
| Backend | Java 21, Spring Boot 3.5, Spring Security, reines SQL mit `JdbcTemplate` |
| Datenbank | PostgreSQL 16, Flyway-Migrationen, Trigger und CHECK-Constraints |
| Panel | eine HTML-Datei mit CSS und JavaScript, ohne Framework; Beispieldaten ohne Server |
| Tests | JUnit 5, Mockito, Testcontainers (echtes PostgreSQL), GitHub Actions |
| Betrieb | Docker Compose: Datenbank, API, nginx |

**Regeln werden doppelt geprüft:** Das Backend lehnt eine falsche Anfrage mit einem klaren Fehlercode ab, und die Datenbank lehnt sie noch einmal per Trigger oder Constraint ab – auch wenn jemand direkt SQL schreibt („zweites Schloss“).

## Qualität
- **126 Tests** – 118 Unit-Tests und 8 End-to-End-Tests über HTTP gegen ein echtes PostgreSQL in Docker ([Details](docs/api/12-tests-and-ci.de.md))
- **CI:** jeder Push auf GitHub baut das Projekt und führt alle Tests aus (Badge oben)
- jeder Endpunkt in drei Sprachen dokumentiert und von Hand mit der echten Datenbank ausprobiert

## Sicherheit
| Thema | Wie |
|---|---|
| Passwörter | BCrypt; nach 5 falschen Passwörtern ist das Konto 15 Minuten gesperrt |
| Anmeldung | JWT, 8 Stunden gültig; die Filiale kommt immer aus dem Token, nie aus der Anfrage |
| Kanäle | HMAC-SHA256-Signatur über Zeit + Inhalt, 5-Minuten-Fenster gegen Wiederholungen, Vergleich in konstanter Zeit |
| QR-Codes | zufällig, einmal gezeigt; gespeichert wird nur der SHA-256; ein Code funktioniert einmal |
| Geheimnisse | nur in `.env` (nie in Git); `.env.example` zeigt die Namen |
| Nachvollziehbarkeit | Audit-Log für Anmeldungen, Statuswechsel, Anrufe, Retouren und Rabatte |
| Netzwerk | Docker-Ports nur auf `127.0.0.1`; CORS nur für das Panel |
| Datenschutz | Bewertungen zeigen nur Vorname + Initiale; WhatsApp-Nummern werden maskiert (DSGVO) |

## Dokumentation
- [01 – Projektumfang](docs/analysis/01-scope.de.md)
- [02 – Rollen und Berechtigungen](docs/analysis/02-roles-permissions.de.md)
- [03 – User Stories](docs/analysis/03-user-stories.de.md)
- [04 – Bestellprozess](docs/analysis/04-order-process.de.md)
- [05 – Bildschirmliste](docs/analysis/05-screens.de.md)
- [06 – Entscheidungen aus dem klickbaren Prototyp](docs/analysis/06-prototype-decisions.de.md)
- [Datenbank – Datenmodell (ER)](docs/database/01-er-model.de.md)
- [API 01 – Anmeldung](docs/api/01-login.de.md)
- [API 02 – Produkte und Verkaufsstatus](docs/api/02-products.de.md)
- [API 03 – Bestellungen (Liste, Details, Kommissionierung starten)](docs/api/03-orders.de.md)
- [API 04 – Signierte Bestellungen von einem Kanal](docs/api/04-channel-orders.de.md)
- [API 05 – Fertig mit Betragsschutz, Anrufe beim Kunden](docs/api/05-ready-and-calls.de.md)
- [API 06 – Stornierung durch die Filiale](docs/api/06-cancel.de.md)
- [API 07 – Statusmeldungen vom Kanal](docs/api/07-channel-status.de.md)
- [API 08 – Retouren, QR-Übergabe und Erstattung](docs/api/08-returns.de.md)
- [API 09 – Verkaufsbericht und Zahlen der Startseite](docs/api/09-reports.de.md)
- [API 10 – Zeitlich begrenzte Rabatte pro Kanal](docs/api/10-discounts.de.md)
- [API 11 – Kundenbewertungen](docs/api/11-reviews.de.md)
- [12 – Tests und Continuous Integration](docs/api/12-tests-and-ci.de.md)
- [Das Panel](prototype/panel.html) (v1.0.1) – eine HTML-Datei in drei Sprachen; im Browser mit Beispieldaten, mit der echten Datenbank, wenn das Backend läuft

## Farbsprache des Panels
Farben bedeuten immer dasselbe, damit Filialmitarbeitende eine Liste auf einen Blick verstehen – im Tag- und im Nachtmodus.

| Farbe | Bedeutung | Beispiel |
|---|---|---|
| 🔵 Blau / 🟤 Braun | Der Kanal: **HTGO Market** / **GK Market** (Kopfzeilen, Hinweise, Berichte) | Banner für neue Bestellungen in der Kanalfarbe |
| 🟢 Grün | Gut / kann jetzt weitergehen | Aktive Bestellungen, Produkt im Verkauf, *Kurier ist in der Filiale, um die Bestellung abzuholen*, Retoure angenommen |
| 🟣 Lila | Kurier ist unterwegs | *Kurier auf dem Weg zur Filiale*, *Kurier unterwegs zur Lieferadresse* |
| 🟠 Orange | Bald Aufmerksamkeit nötig | Bestellung *verspätet* (ab 6 Min.), *Kurier bringt eine Retoure zur Filiale* |
| 🔴 Rot | Jetzt handeln / gesperrt | Bestellung *stark verspätet* (ab 12 Min.), offene Retouren, Betragsgrenze überschritten, Stornierung |
| ⚪ Grau | Noch nicht möglich | *Stornieren* bevor ein Grund gewählt ist, Schalter aus |

## Nächste Version
Im Panel entworfen und klickbar, aber noch nicht auf dem Server:
- **WhatsApp-Erinnerungen** bei verspäteten Bestellungen an die Mitarbeiter im Dienst (mit Einwilligung, Betriebsrat)
- **Benutzer- und Filialverwaltung** – Admin-Bereich für Verkäufer, Filialen und Rollen
- eine **React**-Version des Panels und Produktfotos, die der Verkäufer hochlädt
- echte Kanalanbindungen statt des Simulators

---
*HTGO Market, GK Market und Lindenkorb sind fiktive Marken für dieses Projekt. Alle Personen und Daten sind erfunden.*
