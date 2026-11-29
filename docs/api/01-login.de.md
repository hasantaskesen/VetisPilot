# API 01 – Anmeldung

🇬🇧 [English](01-login.md) · 🇩🇪 **Deutsch** · 🇹🇷 [Türkçe](01-login.tr.md)

Der erste Teil des Backends, der mit der echten Datenbank arbeitet. Er deckt [US-01 (Anmelden), US-02 (Schutz vor Passwort-Raten) und US-22 (deaktivierte Konten)](../analysis/03-user-stories.de.md) ab. Code: [`backend/src/main/java/com/vetispilot/auth`](../../backend/src/main/java/com/vetispilot/auth).

## 1. Endpunkte
| Methode | Pfad | Anmeldung nötig | Was passiert |
|---|---|---|---|
| POST | `/api/v1/auth/login` | nein | E-Mail + Passwort rein → Token + Benutzer raus |
| GET | `/api/v1/auth/me` | ja | liefert den angemeldeten Benutzer |
| GET | `/api/v1/system/info` | nein | Name, Version, Sprachen, Kanäle |
| GET | `/actuator/health` | nein | `{"status":"UP"}`, wenn das Backend läuft |

Jeder andere Pfad antwortet ohne gültiges Token mit **401**. Das Token steht im Header `Authorization: Bearer <token>`.

**Beispiel**
```http
POST /api/v1/auth/login
{"email": "nadia.brenner@lindenkorb.example", "password": "Nadia#2026"}

200 OK
{"token": "eyJ…", "expiresAt": "2026-11-28T06:08:07Z",
 "user": {"id": 2, "fullName": "Nadia Brenner", "role": "BRANCH_EMPLOYEE", "branchId": 2, "language": "tr", "mustChangePassword": false}}
```

## 2. Regeln
| Situation | Antwort | Audit-Log |
|---|---|---|
| richtige E-Mail und richtiges Passwort | 200 + Token, **8 Stunden** gültig | `LOGIN_SUCCESS` |
| falsches Passwort **oder** unbekannte E-Mail | 401 *„Email or password is incorrect.“* – derselbe Text, damit niemand erfährt, welche Konten es gibt | `LOGIN_FAILED` |
| 5. falsches Passwort in Folge | 429 *„Too many failed attempts …“*, Konto **15 Minuten gesperrt** | `ACCOUNT_LOCKED` |
| Anmeldung während der Sperre (auch mit richtigem Passwort) | 429 | `LOGIN_WHILE_LOCKED` |
| deaktiviertes Konto | 401, derselbe Text wie bei falschem Passwort | `LOGIN_FAILED` |
| leeres Feld | 400 *„Please fill in all required fields.“* | – |

- Eine erfolgreiche Anmeldung setzt den Zähler der falschen Passwörter zurück.
- Bei unbekannter E-Mail prüft der Server trotzdem ein Dummy-Passwort, damit die Antwort genauso lange dauert wie bei einem echten Konto.
- Vereinfachung: Der Zähler zählt falsche Passwörter **in Folge**, nicht nur innerhalb von 15 Minuten (US-02). Ein Zeitfenster kann später ergänzt werden.

## 3. Sicherheitsentscheidungen
| Entscheidung | Warum |
|---|---|
| Passwörter nur als **BCrypt-Hash** | selbst mit einer Kopie der Datenbank kann niemand die Passwörter lesen |
| **JWT** (signiertes Token) statt Server-Session | das Backend bleibt zustandslos; ohne Schlüssel lässt sich das Token nicht ändern |
| Der Signaturschlüssel `JWT_SECRET` steht in `.env` | Geheimnisse kommen nie zu GitHub; mit einem Schlüssel unter 32 Zeichen startet das Backend nicht |
| Anmeldeversuche landen in `audit_log` | die Tabelle nimmt nur INSERT an (Trigger aus V1), Versuche lassen sich also nicht verstecken |

## 4. Demo-Konten
Die Migration [`db/demo/V3__demo_data.sql`](../../backend/src/main/resources/db/demo/V3__demo_data.sql) legt die Filiale *Lindenkorb · Berlin-Spandau*, die Kanäle HTGO Market und GK Market und die vier Mitarbeitenden des Prototyps an (Nadia, Lukas, Mira, Tobias – Passwörter wie auf der Anmeldeseite des Prototyps). Sie liegt in `db/demo`, nicht in `db/migration`: Eine echte Installation setzt `FLYWAY_LOCATIONS=classpath:db/migration` und startet ohne Demodaten.

## 5. Tests
- `AuthServiceTest` – 8 Tests der Regeln oben, ohne Datenbank (feste Uhr).
- `AuthControllerTest` – 9 Tests der Web-Schicht: Statuscodes, JSON, `/me` mit und ohne Token, CORS.
- Von Hand mit der echten PostgreSQL-Datenbank ausprobiert: richtiges Passwort, unbekannte E-Mail, `/me`, 5 falsche Passwörter → Sperre, Zeilen im Audit-Log.

## 6. Das Panel nutzt diese API
Läuft der Prototyp auf diesem Computer (`localhost`), fragt er zuerst `/api/v1/system/info`, ob das Backend läuft:

| Backend | Text unter dem Anmelde-Button | Anmeldung |
|---|---|---|
| läuft | 🟢 *Mit dem Server verbunden – Anmeldung über die echte Datenbank* | über `POST /auth/login`: falsches Passwort, Sperre nach 5 Versuchen und Audit-Log sind echt |
| läuft nicht, oder Panel über GitHub Pages geöffnet | ⚪ *Demo-Modus – mit Beispielkonten* | mit den Beispielkonten in der Seite, wie bisher |

- Das Token bleibt im Browser (nur im Tab oder mit *Angemeldet bleiben* auf dem Gerät) und wird beim Abmelden gelöscht. Eine gemerkte Anmeldung wird nur wiederhergestellt, solange `/auth/me` das Token annimmt (8 Stunden).
- **CORS:** Der Browser lässt das Panel (Port 8767) die API (Port 8080) nur aufrufen, weil die API diese Adresse in `vetispilot.cors.allowed-origins` erlaubt (`CORS_ALLOWED_ORIGINS` in `.env`). Jede andere Adresse bekommt 403. Zwei Tests prüfen das.
- Der Rest des Panels arbeitet noch mit Beispieldaten; die Bildschirme wechseln nach und nach zur API.
