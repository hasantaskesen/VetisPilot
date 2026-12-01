# 12 – Tests und Continuous Integration

🇬🇧 [English](12-tests-and-ci.md) · 🇩🇪 **Deutsch** · 🇹🇷 [Türkçe](12-tests-and-ci.tr.md)

## 1. Zwei Arten von Tests
| Art | Anzahl | Was läuft | Dauer |
|---|---|---|---|
| **Unit-Tests** | 118 | jeweils eine Klasse; die Datenbank wird durch ein Mock ersetzt (Mockito) | wenige Sekunden |
| **Integrationstests** | 8 | die **ganze Anwendung** über HTTP gegen ein echtes **PostgreSQL 16** in einem Wegwerf-Docker-Container (Testcontainers); Flyway führt jede Migration V1 – V11 mit den Demodaten aus | etwa 40 s |

Die Integrationstests prüfen, was ein Mock nicht kann: das SQL selbst, die Trigger und Constraints der Datenbank (das „zweite Schloss“) und Abläufe über mehrere Endpunkte.

| Test | Ablauf |
|---|---|
| Migrationen | jede Migration lief, Demodaten und beide Kanäle sind da |
| Anmeldung | falsches Passwort → 401, ohne Token → 401, mit Token → 200 |
| signierte Bestellung + Rabatt | −30 % auf Vollmilch → zweiter Rabatt darauf abgelehnt → falsche Signatur 401 → Bestellung 201 → erneut gesendet 200 `duplicate` → Zeile speichert **0,90 €** und den Rabatt → Beenden behält den Preis |
| geteilte Bestellung | 8 × 5,2 L Wasser → **3 Teile** → Stornieren von Teil 1 storniert alle drei |
| Retoure | Anfrage → QR vor der Genehmigung abgelehnt → genehmigen → Kurier unterwegs / in der Filiale → Einmalcode (nur sein SHA-256 wird gespeichert) → gescannt → erstattet → zweiter Scan 404 |
| Berichte und Bewertungen | HTGO 4,8 aus 8 Bewertungen; Durchschnittskorb = Umsatz ÷ (Bestellungen − Stornos); unbekannter Zeitraum 400 |
| MHD | ein Produkt mit abgelaufenem MHD: nicht im Verkauf, nicht freigebbar, nicht im Rabatt, Bestellung mit 422 abgelehnt, Bestellzeile vom Trigger abgelehnt |
| Datenbankregeln | 80 % Rabatt vom CHECK abgelehnt; „Kunde nicht erreichbar“ ohne zwei Anrufe vom Trigger abgelehnt – beides direkt in SQL, ohne Backend |

Code: [`backend/src/test/java/com/vetispilot/it`](../../backend/src/test/java/com/vetispilot/it). Die Tests bringen eigene Testschlüssel mit; keine `.env` nötig. Ohne Docker werden sie übersprungen, nicht als Fehler gewertet.

## 2. Ausführen
```powershell
cd backend
./mvnw verify
```
Für die Integrationstests muss Docker Desktop laufen. Docker Engine 29 lehnt alte API-Versionen ab, daher fragt [`docker-java.properties`](../../backend/src/test/resources/docker-java.properties) mit API 1.44.

## 3. Continuous Integration (GitHub Actions)
[`.github/workflows/ci.yml`](../../.github/workflows/ci.yml) führt bei jedem Push auf `main` und bei jedem Pull Request `./mvnw -B verify` aus: Java 21, Maven-Cache, alle 126 Tests inklusive echter Datenbank. Die Testberichte werden 7 Tage aufbewahrt. Das Badge oben in der README zeigt das Ergebnis des letzten Laufs.
