# chartlists
[![CI/CD](https://github.com/chhex/chartlists/actions/workflows/ci-cd.yml/badge.svg)](https://github.com/chhex/chartlists/actions/workflows/ci-cd.yml)
Musik-Charts von Websites scrapen, als datierte Listen speichern und als
rollende Playlists in Musikdiensten (zuerst Spotify) bereitstellen.

Live (hinter Cloudflare Access): **https://playlists.comprarli.com**

## Konzept (Kurzfassung)

```
Quelle ──(Scrape)──► Liste (Titel + Datum) ──► Playlist (auf Dienst X)
```

- Jeder Scrape-Lauf erzeugt eine Liste, z.B. "Bluegrass Today Weekly – 27.11.2026".
- Pro Quelle eine rollende Playlist (Inhalt + Name werden jede Woche ersetzt);
  die Historie liegt in der App.
- Matching konservativ; unsichere Treffer landen in einer nicht blockierenden
  Approval-Queue (✅ / ✏️ Spotify-Link / ❌ diese Woche nicht).
- Einziges Gedaechtnis: bestaetigte Matches (Song + Dienst → externe ID).

## Schritte

1. Skelett + Deployment ✅
2. Erster Scraper (Bluegrass Today Weekly), Liste ansehen ✅
3. Alle drei Charts + Scheduler, Tasks-Seite ✅
4. Spotify-Anbindung (OAuth, Testplaylist) ✅
5. Matcher (Suchreihe, Score, Schwellen kalibriert) ✅
6. SEARCH_MATCH (Status) + Approval-Queue ✅
7. Playlist-Writer (rollend, öffentlich) ✅
8. Mehrere Spotify-Konten, Einladungslinks, Tokens verschlüsselt ✅
9. Freitags-Fahrplan, ereignisgesteuertes Matching und Schreiben ✅

## Ideen / nächste Schritte

Zugang: die ganze App liegt hinter **Cloudflare Access** (erlaubte E-Mails, Login per PIN oder Cloudflare/Google).

### Erledigt
- Modell geöffnet (V10), Navigation nach Anbieter (0.11.0), **Roots Music Report** (V11, 0.12.0):
  Bluegrass, Country, Folk, Blues – Playlists privat
- Mehrere Spotify-Konten mit Einladungslink und verschlüsselten Tokens, RMR R&B (V14/V15, 0.15.0)
- Freitags-Fahrplan, neue Liste und Queue-Entscheide schreiben die Playlist sofort (V16, 0.16.0)
- Bluegrass Today Monthly, Monitor Latino Salsa RD (Jahres-Chart, Periodizität `YEARLY`) (V17, 0.17.0)
- Monitor Latino Bachata RD (V18, 0.17.1)

### Als Nächstes
1. ~~**Modell öffnen + Roots Music Report**~~ als erste neue Quelle – Quelle statt Parser, gemeinsame
   Kernfelder + `EXTRA` (JSONB), `PREVIOUS_PERIOD_RANK`/`PERIOD_SPINS` (✅ V10); ein Parser für mehrere Genres
   (`/charts/view/song/genre/{genre}/weekly`: Bluegrass, Blues, Folk, R&B, Sub-Genres wie Blues Rock, Soul).
   Playlists zuerst **privat** (`IS_PUBLIC = false`; laut deren Terms nur persönliche, nicht-kommerzielle
   Nutzung) – anfragen, sobald es läuft
2. **Bluegrass Today Monthly** – fällt beim Modell-Umbau mit ab (Spalten LM, Rank, Total Spins;
   Playlist-Name mit Monat)

### Eigene, abgeleitete Charts (`CHART_LIST.ORIGIN = 'DERIVED'`)
3. **Jahres-Chart** aus den Weekly-Daten (Spins summiert), z. B. „Bluegrass Today 2026“
4. **Kombinierte Playlist** aus Weekly, Grassicana und Gospel
5. **Aufsteiger-Playlist** – die Songs mit dem stärksten Anstieg der letzten Wochen

### Weitere Quellen
6. **Salsa, Bachata, weitere Bluegrass-Sites** – Latin braucht eine andere Quelle als Roots Music Report.
   Pro Quelle vorher prüfen: öffentlich zugänglich? Auslesen erlaubt? Wie gut matcht das Genre auf Spotify?

### Später, bei echtem Interesse
7. **App öffentlich lesbar** – Übersicht, Listen, Queue ohne Knöpfe; Aktionen nur mit eigenem Google-Login
   (Spring Security, CSRF); dann Cloudflare Access abschalten
8. **Benutzer und Rollen** für Family & Friends – Admin, Kurator pro Chart, öffentlich (Konten für Playlists
   gibt es schon über Einladungen; Development Mode erlaubt höchstens 5)

### Irgendwann
9. **MusicBrainz/ISRC** – objektive Song-Identität: ISRC aus dem Match → MusicBrainz-ID an der Suchbasis

## Stack

Java 21, Spring Boot 3.4, Maven, Thymeleaf, Spring JDBC, Postgres 17, Flyway.
Tests mit Testcontainers (`mvn verify`).

## Lokale Entwicklung

```bash
cp .env.example .env          # Werte setzen
docker compose up -d db
./bootstrap-local.sh          # App-User anlegen (einmalig)
docker compose up --build -d
```

Startseite: http://localhost:8080 – Quellen mit "Jetzt scrapen", neueste Listen, Status.

Alternativ direkt aus der IDE starten (DB im Container laeuft, Port 5432).

## Deployment auf NUC 2 – einmalige Einrichtung

### 1. Repo

```bash
gh repo create chartlists --private --clone
# Dateien hineinkopieren, dann:
git add . && git commit -m "Schritt 1: Skelett + Deployment" && git push -u origin main
```

Der erste Push startet den Workflow – `deploy` wartet, bis der Runner da ist.

### 2. Self-hosted Runner auf NUC 2

GitHub → Repo → Settings → Actions → Runners → *New self-hosted runner* (Linux x64).
Auf NUC 2 als User `runner` in eigenem Verzeichnis installieren, z.B.
`~/actions-runner-chartlists`. Beim `config.sh` das Label **`nuc2`** angeben
(der Workflow verlangt `[self-hosted, Linux, nuc2]`), danach als Dienst:

```bash
sudo ./svc.sh install runner && sudo ./svc.sh start
```

### 3. Secrets auf NUC 2

```bash
sudo mkdir -p /opt/chartlists
sudo cp .env.example /opt/chartlists/.env     # oder neu anlegen
sudo chown runner: /opt/chartlists/.env && sudo chmod 600 /opt/chartlists/.env
# Echte Passwoerter setzen: openssl rand -base64 24
```

### 4. Cloudflare Tunnel "nuc2"

Zero Trust → Networks → Tunnels → `nuc2` → Public Hostname hinzufuegen:

- Subdomain `playlists`, Domain `comprarli.com`
- Service: `HTTP` → `localhost:8083`

### 5. Cloudflare Access

Zero Trust → Access → Applications → Self-hosted, Domain
`playlists.comprarli.com`, gleiche Policy wie bei Blickwinkel.

### Test

Workflow neu starten (Actions → CI/CD → *Re-run*), danach
https://playlists.comprarli.com aufrufen: Nach dem Access-Login erscheint die
Statusseite mit **DB ok** und Flyway **1 – baseline**.

## Tasks und Scheduler

Seite **Tasks**: alle geplanten Tasks mit Quelle, Schedule, naechstem und letztem
Lauf. „Jetzt ausfuehren“ und Aktivieren/Deaktivieren wirken sofort (ohne Neustart).

- Tabelle `scheduled_task` (Cron im Spring-Format, 6 Felder, Zone Europe/Zurich),
  Laufprotokoll in `task_run`
- Default: täglich 09:15 für Weekly, Grassicana, Gospel – dank Duplikat-Schutz
  schadet ein Lauf ohne neue Daten nicht
- **Mehrere Zeiten pro Task**: Cron-Ausdrücke mit `|` trennen; der Task läuft zur frühesten.
  **Freitags-Fahrplan** (V16): die drei BGT-Charts zusätzlich freitags stündlich 12:05–23:05
  (`0 15 9 * * * | 0 5 12-23 * * FRI`) – Bluegrass Today veröffentlicht freitags
- **Neue Liste → sofort weiter**: speichert ein Scrape eine neue Liste, laufen gleich das Matching dieser
  Liste und das Schreiben ihrer Playlist (Ergebnis in der Task-Meldung). Geschrieben wird nur, wenn die
  Playlist schon existiert oder einem Konto zugewiesen ist – nie eine neue im Standardkonto als Nebeneffekt.
  Fehler dabei lassen den Scrape nicht scheitern; `MATCH_SPOTIFY` 09:30 und `WRITE_SPOTIFY` 09:45 bleiben
  als Sicherheitsnetz
- **Queue → sofort weiter**: Übernehmen, Link, Korrektur mit sicherem Treffer und Zurücksetzen schreiben die
  betroffenen Playlists gleich nach (gleiche Regel); die Meldung zeigt das Ergebnis
- `SCHEDULER_ENABLED`: lokal aus (Default), auf dem NUC an (docker-compose.nuc.yml)
- Cron aendern vorerst per SQL, z.B.
  `UPDATE scheduled_task SET cron = '0 30 8 * * FRI' WHERE code = 'SCRAPE_GOSPEL';`
  (danach Task kurz deaktivieren/aktivieren oder App neu starten)

## Navigation

Gegliedert nach **Anbieter** (`SITE`): Übersicht mit einem Block pro Anbieter (Charts, neueste Liste,
Playlist), pro Anbieter eine Seite `/sites/{id}` mit allen Listen. Neue Anbieter erscheinen automatisch
in der Navigation. Die Queue bleibt eine Seite (ein Song wird einmal entschieden, egal wo er vorkommt).

## Versionen

Ohne `-SNAPSHOT` – jeder Merge auf main wird deployt. Feature-PR: mittlere Stelle (`0.11.0`), Fix: letzte (`0.11.1`).
Die Version steht im Status-Teil der Startseite.

## Anbieter und Parser

| Anbieter | Parser (`CHART.PARSER`) | Charts | Playlists |
|---|---|---|---|
| Bluegrass Today | `BGT_CHART` (Weekly-Layout mit 8, Monthly-Layout mit 4 Spalten) | Weekly, Grassicana, Gospel, Monthly | Weekly-Charts öffentlich angelegt, Monthly privat |
| Bluegrass Unlimited | `BU_TOP30` (Liste auf bluegrasscountry.org, monatlich) | Top 30 | privat (keine Terms gefunden) |
| Monitor Latino | `MONITOR_LATINO` (JSON in der Seite, `var result`) | Salsa RD, Bachata RD, Jahres-Summe (`YEARLY`, Datum = Ende des Zeitraums; Jahr steht in der URL) | privat (keine Terms gefunden) |
| Roots Music Report | `RMR_SONG_CHART` (ein Parser, Genre steckt in der URL) | Bluegrass, Country, Folk, Blues, R&B; Sub-Genres Acoustic/Soul/Classic Blues | privat (Terms: persönliche Nutzung) |

Roots Music Report: Spalten Trend/TW/LW/Song Title/Band/Artist Name/Sub Genre (über die Kopfzeile gefunden).
Gekürzte Artist-Namen ("Bronwyn") – ist der Name ein Anfang des Slugs im Link (`bronwyn-keith-hynes`),
wird der volle Name als Suchbegriff der Suchbasis verwendet (`EXTRA.searchArtist`), der Schlüssel bleibt.
Bluegrass Unlimited: von Hand gepflegte `<ol>`-Liste – Titel in `<strong>`, Strich mal innen, mal aussen, mal fehlend;
Klammer „(#3 last month, 6 months …)“ oder „(4, 13)“, Vormonat-Tie „T30“ → `*30`; „(tie).“ teilt den Rang;
nur die erste Liste (die zweite ist der Vormonat). Chart-Datum = Monatserster, Playlist „… · November 2026“.

Neue Chart desselben Anbieters = Zeilen in `CHART`, `CHART_MUSIC_GENRE`, `SCHEDULED_TASK`, `CHART_PLAYLIST`.

## Datenmodell

```
SITE ──1:n──► CHART (Reihe, z.B. Weekly; PERIODICITY) ──n:m── MUSIC_GENRE
                └──1:n──► CHART_LIST (datiert) ──1:n──► CHART_ENTRY
```

`CHART_ENTRY` (seit V10 quellen-neutral):
- typisierte Kernspalten: `LIST_POSITION`, `CURRENT_RANK`, `TIE`, `PREVIOUS_PERIOD_RANK` (Vorwoche/Vormonat, roh),
  `ARTIST`, `SONG_TITLE`, `LABEL`, `SONGWRITERS`, `PERIOD_SPINS` (Spins dieser Periode – damit rechnen abgeleitete Charts)
- `EXTRA` (JSONB): quellspezifische Anzeigefelder, z. B. Bluegrass Today `twoWeeksAgoRank`, `spinsLw`, `spins2w`,
  `spinsTotal`. Bekannte Schlüssel mit Spaltentitel in `ExtraField`; unbekannte werden generisch angezeigt
- Listen-Ansicht zeigt nur Spalten mit Werten; Titel nach Periode (TW/LW, TM/LM)

Namenskonvention DB: Modellnamen in Grossbuchstaben mit `_` an Wortgrenzen
(`ChartList` → `CHART_LIST`). Postgres speichert ungequotet klein; Abfragen
funktionieren in beiden Schreibweisen.

## Matcher (Schritt 5)

```
CHART_ENTRY ──n:0..1──► SEARCH_BASIS (Schlüssel fix, Suchbegriffe editierbar)
                          └──1:n──► CHART_ENTRY_SEARCH (pro MUSIC_SERVICE) ──1:n──► CHART_ENTRY_SEARCH_RESULT
```

- Neue Chart-Einträge werden beim Scrapen mit ihrer `SEARCH_BASIS` verknüpft
  (Schlüssel = normalisierter Artist/Titel; dieselbe Basis über Wochen und Charts)
- Suche als Reihe, Abbruch sobald ein Treffer „sicher“ ist (≥ 0.90):
  1. `track:"Titel" artist:"Artist"`
  2. nur wenn der Artist „And“ enthält: dasselbe mit „&“ (Chart „X And Y“, Spotify „X & Y“)
  3. `track:"Titel"` allein – den Artist prüft der Score
  4. Titel + Artist als Freitext
- Treffer aller Versuche werden zusammengeführt (pro Track einmal), bewertet, die besten 10 gespeichert;
  als Suchbegriff wird die Abfrage gespeichert, die den besten Treffer lieferte (bei 0 Treffern alle, mit „ | “)
- Score 0–1 (60 % Titel, 40 % Artist, Jahr, Live/Karaoke-Abzug);
  Ampel 🟢 ≥ `MATCH_THRESHOLD_SURE` (0.90), 🟡 ≥ `MATCH_THRESHOLD_UNCERTAIN` (0.60)
- Task `MATCH_SPOTIFY` (vorerst inaktiv) sucht nur noch nie gesuchte Basen;
  in der Listen-Detailansicht „Diese Liste (neu) suchen“ fürs Kalibrieren
- `SEARCH_MATCH` (eine Zeile pro Suchbasis + Dienst, entsteht mit der ersten Suche) hält fest, was gilt:

  | Status | Bedeutung | Track-ID | Playlist |
  |---|---|---|---|
  | `AUTO` | sicherer Treffer | ✔︎ | ✔︎ |
  | `APPROVED` | Kandidat von Hand bestätigt | ✔︎ | ✔︎ |
  | `MANUAL_LINK` | Link von Hand eingefügt | ✔︎ | ✔︎ |
  | `OPEN` | kein sicherer Treffer → Queue | – | – |
  | `ERROR` | bisher nur Fehler → Queue, wird erneut gesucht | – | – |

  Regeln: Fehler überschreiben nie einen bestehenden Match; AUTO bleibt AUTO, auch wenn eine
  neue Suche nur unsicher ist; APPROVED/MANUAL_LINK fasst der Matcher nie an.
  Rückverfolgung zur Liste über `CHART_LIST → CHART_ENTRY → SEARCH_BASIS → SEARCH_MATCH`.

## Approval-Queue (Schritt 6)

- `/queue`: Songs der **aktuellen** Listen (pro Chart die neueste) mit Match `OPEN` oder `ERROR`,
  pro Song einmal, mit allen Charts/Rängen, in denen er steht. Zähler in der Navigation.
- Aktionen (in der Queue und in der Listen-Ansicht unter „bearbeiten“):
  - ✅ Kandidat übernehmen → `APPROVED`
  - ✏️ Spotify-Link einfügen (`open.spotify.com/track/…`, `spotify:track:…` oder ID) → `MANUAL_LINK`
  - 🔎 Suchbegriff korrigieren → `SEARCH_BASIS` geändert (`CORRECTED`), Match zurückgesetzt, sofort neu gesucht
  - ↩️ Zurücksetzen (nur Listen-Ansicht) → `OPEN`, Song wartet wieder in der Queue
  - ❌ Diese Woche nicht → `CHART_ENTRY.SKIPPED_AT` auf den Einträgen der aktuellen Listen;
    nächste Woche erscheint der Song wieder (kein Gedächtnis). In der Liste rückgängig zu machen.
- Was nicht entschieden wird, bleibt in der Queue; die Playlist wird ohne diese Songs geschrieben.

## Playlist-Writer (Schritt 7)

- `CHART_PLAYLIST`: pro Chart und Dienst eine **rollende** Playlist; `IS_PUBLIC` gilt nur beim Anlegen,
  danach wird die Sichtbarkeit in Spotify umgestellt (der Writer ändert sie nie)
- Inhalt = gültige Matches (AUTO, APPROVED, MANUAL_LINK) der **aktuellen** Liste in Chart-Reihenfolge,
  doppelte Tracks einmal
- Name `Bluegrass Today Weekly · 27.11.2026`; Beschreibung
  `bluegrasstoday.com · <Chart-Titel der Website> (<URL>) · inoffiziell, automatisch erstellt · 47 von 50 Songs`
  (Spotify zeigt Beschreibungen als reinen Text, max. 300 Zeichen)
- Geschrieben wird nur bei Änderung (neue Liste oder andere Tracks); fehlt die Playlist (404), wird sie neu angelegt
- Spotify-Endpunkte seit Feb 2026: `POST /me/playlists`, `PUT /playlists/{id}/items`, `PUT /playlists/{id}`
- Tagesablauf: 09:15 Scrapen → 09:30 Matching (`MATCH_SPOTIFY`, jetzt aktiv) → 09:45 Schreiben (`WRITE_SPOTIFY`)
- Listen-Ansicht: „Jetzt in Playlist schreiben“ (nur aktuelle Liste); Startseite: Übersicht der Playlists

## Spotify

Seite **Spotify**: mehrere Konten verbinden, Standardkonto, Testplaylist, Trennen, Einladungen.
Unterseite **Playlists und ihre Konten**: pro Chart das Konto, dem die Playlist gehört.

- Schlanker OAuth Authorization Code Flow: `/spotify/connect` → Spotify →
  `/spotify/callback` (mit `state` gegen CSRF, `show_dialog=true`, damit man das Konto wechseln kann).
  Refresh-Token in `spotify_account`, Access-Token wird bei Bedarf automatisch erneuert (auch für den Scheduler).
- **Mehrere Konten** (V14): eine Zeile pro Spotify-User. Das **Standardkonto** wird für die Suche (Matching)
  verwendet und für Playlists, die noch keinem Konto gehören. Neu verbinden desselben Users ersetzt nur die Tokens.
- **Eine Playlist gehört genau einem Konto** (`CHART_PLAYLIST.SPOTIFY_ACCOUNT_ID`, gesetzt beim Anlegen).
  Nur dessen Token darf sie ändern; wer die Liste sonst noch will, folgt ihr in Spotify.
  - *Umhängen*: im neuen Konto wird sofort eine neue Playlist angelegt, optional wird die alte im alten
    Konto entfernt (`DELETE /me/library` – Spotifys „Löschen“).
  - *Übernehmen*: eine bestehende Playlist des Kontos (Link einfügen) wird ab jetzt gepflegt – Name,
    Beschreibung und Inhalt werden überschrieben. Geprüft wird, dass sie dem Konto gehört.
  - Trennen geht erst, wenn dem Konto keine Playlists mehr gehören; das Standardkonto erst, wenn ein
    anderes Standard ist.
- **Einladungen**: Einladungslink erstellen (einmal verwendbar, 48 Stunden gültig, gespeichert wird nur der
  SHA-256-Hash). Die eingeladene Person sieht nur `/invite/…` (Erklärung, auf Englisch) und die
  Zustimmungsseite von Spotify, danach „Connected – thank you!“. Kein Zugang zur App, keine Tokens per Mail.
  Widerrufen kann sie jederzeit selbst in Spotify unter *Konto → Apps verwalten*.
- **Tokens verschlüsselt** (AES-256-GCM, Format `v1:…`). Schlüssel `SPOTIFY_TOKEN_KEY` nur in der `.env`.
  Bestehende Klartext-Tokens werden beim Start einmal verschlüsselt. Ohne Schlüssel: Klartext + Warnung
  auf der Spotify-Seite. Schlüssel nicht ändern – sonst alle Konten neu verbinden.
- Scopes: nur `playlist-read-private playlist-modify-private playlist-modify-public`
- Spotify lässt den Refresh-Token nach 6 Monaten ablaufen → Seite zeigt das Datum pro Konto
- Development Mode (seit Feb 2026): höchstens 5 Personen, jede im Spotify-Dashboard unter
  *User Management* eingetragen; `POST /me/playlists`, `/playlists/{id}/items`, `DELETE /me/library`
- Konfiguration: `SPOTIFY_CLIENT_ID`, `SPOTIFY_CLIENT_SECRET`, `SPOTIFY_REDIRECT_URI`, `SPOTIFY_TOKEN_KEY`
  (siehe `.env.example`). Lokal die App über `http://127.0.0.1:8080` aufrufen.

### Einrichtung für Einladungen (einmalig)

1. Schlüssel erzeugen und in `/opt/chartlists/.env` eintragen:
   `echo "SPOTIFY_TOKEN_KEY=$(openssl rand -base64 32)" | sudo tee -a /opt/chartlists/.env`
   – danach deployen/neu starten. Auf der Spotify-Seite steht dann „verschlüsselt gespeichert“.
2. Spotify-Dashboard → App → *User Management*: Name und Spotify-E-Mail der eingeladenen Person eintragen.
3. Cloudflare Zero Trust → Access → Applications → *Add* → Self-hosted, zweimal:
   - `playlists.comprarli.com` Pfad `invite` – Policy mit Action **Bypass**, Include *Everyone*
   - `playlists.comprarli.com` Pfad `spotify/callback` – ebenso
   Spezifischere Pfade haben Vorrang vor der Application für die ganze Domain; der Rest bleibt geschützt.
4. Auf der Spotify-Seite Einladungslink erstellen, kopieren und schicken.

## Tests

- `mvn test` – nur Unit-Tests (z.B. Parser gegen Fixture), kein Docker noetig
- `mvn verify` – zusaetzlich *IT-Tests mit Testcontainers (Docker noetig)

Die Parser-Fixture `src/test/resources/fixtures/bgt-weekly-2026-11-27.html` ist
bewusst gekuerzt (Chart-Kopf + 7 Zeilen mit Sonderfaellen) – das Repo ist
oeffentlich, die Originalseite urheberrechtlich geschuetzt.

## Ports auf NUC 2

| App          | Host-Port |
|--------------|-----------|
| comprarli    | 8082      |
| chartlists   | 8083      |
