# VetisPilot

🇬🇧 [English](README.md) · 🇩🇪 **Deutsch** · 🇹🇷 [Türkçe](README.tr.md)

[![CI](https://github.com/hasantaskesen/VetisPilot/actions/workflows/ci.yml/badge.svg)](https://github.com/hasantaskesen/VetisPilot/actions/workflows/ci.yml)

**Multi-Channel Orders** – ein Händler-Panel für Bestellungen aus zwei Lieferkanälen.

VetisPilot ist ein Multi-Channel-Bestellmanagementsystem. Ein Lebensmittelgeschäft oder Restaurant erhält Bestellungen über zwei (fiktive) Lieferplattformen, **HTGO Market** und **GK Market**, und verwaltet sie alle in einem einzigen Panel: Bestellungen, Produkte, Filialen, Retouren und Verkaufsberichte.

> 🚧 In Arbeit – Analyse abgeschlossen, klickbarer Prototyp **v1.0.1** getestet, Datenbank entworfen; aktuell entsteht das **Backend** (Anmeldung und Produkt-API fertig).

**▶️ Live-Demo:** [klickbares Panel öffnen](https://hasantaskesen.github.io/VetisPilot/prototype/panel.html) – Anmeldung mit `nadia.brenner@lindenkorb.example` / `Nadia#2026` (Beispieldaten, nichts wird gespeichert).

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

## Geplante Funktionen
- **Dashboard:** Tagesumsatz, aktive Bestellungen, offene Retouren
- **Bestellungen:** nach Kanal gefiltert (HTGO / GK), Statusablauf: Offen → In Kommissionierung → Bereit → Unterwegs → Zugestellt (inkl. Stornierung / Retoure)
- **Produkte:** anlegen, bearbeiten, löschen, Preis, Foto, vorrätig / nicht vorrätig
- **Filialen & Benutzerprofil**
- **Berichte:** HTGO-Umsatz, GK-Umsatz, Produktbericht
- **Admin-Panel:** Händler, Filialen und Benutzer verwalten
- **Rollen:** Admin, Händler, Filialmitarbeiter
- **Sprachen:** Benutzeroberfläche auf Englisch, Deutsch und Türkisch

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
- [Klickbarer Prototyp des Panels](prototype/panel.html) (v1.0.1) – Anmeldung, Bestellungen mit Hinweisen und geteilten Bestellungen, Kommissionierung mit Betragsschutz, Produkte und Verkaufsstatus, Retouren mit QR-Übergabe, Berichte, Bewertungen, Tag-/Nachtmodus (Beispieldaten; Datei im Browser öffnen)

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

## Technologie
| Schicht | Technologie |
|---|---|
| Backend | Java, Spring Boot (REST API) |
| Datenbank | PostgreSQL (Docker) |
| Frontend | React |
| Kanal-Simulator | Kleiner separater Dienst, der realistische Bestellungen sendet |
| Infrastruktur | Docker Compose |

## Roadmap
1. Analyse – Umfang, Rollen, User Stories, Bestellprozess, Bildschirmliste
2. Datenbankdesign – ER-Diagramm, PostgreSQL in Docker
3. Backend – Authentifizierung, Produkte, Filialen, Bestellungen, Retouren
4. Kanal-Simulator – Bestellgenerator für HTGO und GK
5. Frontend – Login, Dashboard, Bestellungen, Produkte, Berichte
6. Berichte und Admin-Panel
7. Abschluss – Docker Compose, Screenshots, Architektur, Sicherheit

## Sicherheit
Geplant: Passwort-Hashing mit BCrypt, Login per JWT, rollenbasierte Zugriffskontrolle, HMAC-signierte Kanalbestellungen, Eingabevalidierung, Begrenzung von Login-Versuchen, Geheimnisse in `.env`, Audit-Log. Details folgen.

---
*HTGO Market und GK Market sind fiktive Marken, die für dieses Projekt erstellt wurden.*
