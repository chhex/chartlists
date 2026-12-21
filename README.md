# Chartlists
[![CI/CD](https://github.com/chhex/chartlists/actions/workflows/ci-cd.yml/badge.svg)](https://github.com/chhex/chartlists/actions/workflows/ci-cd.yml)

Scrapes music charts from websites, stores them as dated lists and keeps them as
**rolling playlists** on streaming services (Spotify for now).

The application currently knows only one user role: the admin. It has **no login of its own** and relies on
an authenticating proxy in front of it – here Cloudflare Access, where the admins' e-mail addresses are allowed.
Never expose it to the internet without such a proxy: anyone reaching it could trigger scrapes and change playlists.

## How it works

```
Chart website ──(scrape)──┐
Spreadsheet ───(import)───┴► dated list ──(match)──► Spotify tracks ──(write)──► rolling playlist
                                                                    └──(page)───► chart page with play buttons
```

- **Scrape**: every chart is fetched on a schedule. Each new edition becomes a dated list,
  e.g. "Bluegrass Today Weekly – 27.11.2026". The history stays in the app.
  *Uses:* [jsoup](https://jsoup.org) to fetch and parse the HTML pages; Jackson (part of Spring Boot) for
  data embedded as JSON (Monitor Latino); Spring JDBC (`JdbcClient`) and PostgreSQL to store lists and entries,
  source-specific fields as JSONB.
- **Import**: a list can also be uploaded as a spreadsheet (.xlsx/.xls) or CSV, optionally **under embargo**
  until a release time (e.g. Friday 8:00 America/Chicago). Columns are found by their header (Rank/TW,
  LW/LM, Artist, Title/Song, Label). Matching starts right away, so the queue can be worked through before
  the release; no playlist shows the list until then, and a check every 5 minutes writes the playlists at
  release time. Charts that only get lists by import (e.g. a year-end list) have `PARSER = 'IMPORT'`
  and `PERIODICITY = 'ONE_OFF'`.
  If the scraper later finds the same edition (same date), the imported list is kept.
  *Uses:* [Apache POI](https://poi.apache.org) to read spreadsheets; CSV is read by a few lines of Java.
- **Match**: each song is searched on Spotify and scored (title, artist, year, live/karaoke versions).
  Sure matches (score ≥ 0.90) are used directly. Everything else goes to a non-blocking **approval queue**,
  where the admin confirms a candidate, pastes a Spotify link, corrects the search term or skips the song
  for this week. A song is decided once and reused in later weeks and in other charts.
  In practice the large majority of songs match automatically; a few are simply not on Spotify.
  *Uses:* the [Spotify Web API](https://developer.spotify.com/documentation/web-api) search, called with
  Spring's `RestClient`; scoring is plain Java (`java.text.Normalizer` for accents, Levenshtein similarity
  in `MatchScorer`) – no external matching library.
- **Write**: there is one playlist per chart. Each new edition replaces its content and its name
  ("Bluegrass Today Weekly · 27.11.2026"), so followers always see the current chart.
  Songs still waiting in the queue are left out and added at their chart position once decided.
  *Uses:* the Spotify Web API playlist endpoints via `RestClient`; OAuth 2.0 authorization code flow
  implemented directly (no Spring Security); tokens encrypted with the JDK's AES-GCM (`javax.crypto`).
- **Chart page**: `/charts/{code}/page` shows the current list of a chart like on its website – rank,
  movement, last week, song, label – with a play button per song. One Spotify player sits on top; a row's
  button loads its track into it (pause/resume with the same button). The page is rendered live from the
  database, so it is always as current as the playlist (approvals and corrections included) and respects an
  embargo and a top-N limit. Songs not found on Spotify are marked. The page is self-contained (own styles,
  no app navigation), so it could later be written out as a static file for another website.
  *Uses:* the [Spotify iFrame API](https://developer.spotify.com/documentation/embeds/references/iframe-api)
  (`createController`, `loadUri`, `play`); without a Spotify login the embed plays 30-second previews.
- **Timing**: charts are fetched by scheduled, recurring tasks. When a scrape finds a new edition, its songs are
  matched and its playlist is written right away. Bluegrass Today posts its weekly charts on Friday morning
  (Central Time); the daily run on Saturday morning (Zurich time) picks them up.
  *Uses:* Spring's `TaskScheduler` with cron triggers; the schedules live in the database (table
  `SCHEDULED_TASK`), so tasks can be enabled, disabled and run on demand from the *Tasks* page without a restart.
- **UI**: server-side HTML with [Thymeleaf](https://www.thymeleaf.org); texts in `messages.properties`.

## Formats

The pipeline has two documented contracts, both with a version number:

- **Input format** `chartlists.input/1` – one edition of a chart as its source publishes it, nothing about
  Spotify. **Every scraper and importer produces it**; from there on every list goes the same way (store,
  search, match, queue, playlist, chart page). In memory it is `ParsedChart.ParsedEntry`; as JSON it is
  described by [`docs/formats/chartlists.input-1.schema.json`](docs/formats/chartlists.input-1.schema.json).
  A file is self-describing – three parts of data and one optional instruction:

  ```json
  {
    "format": "chartlists.input/1",
    "chart": {
      "code": "BGT_WEEKLY",
      "name": "Bluegrass Today Weekly Airplay Chart",
      "periodicity": "WEEKLY",
      "source": { "name": "Bluegrass Today", "url": "https://bluegrasstoday.com/charts/" },
      "genres": ["Bluegrass"]
    },
    "edition": {
      "title": "Bluegrass Today Weekly Airplay Chart – 18.12.2026",
      "chartDate": "2026-12-18",
      "releaseAt": "2026-12-18T08:00:00-06:00",
      "sourceUrl": "https://bluegrasstoday.com/charts/",
      "retrievedAt": "2026-12-19T09:15:02+01:00",
      "origin": "SCRAPE"
    },
    "entries": [
      { "rank": 1, "previous": "2", "artist": "Authentic Unlimited", "title": "City Of Angels", "label": "Billy Blue" },
      { "rank": 2, "tie": true, "previous": "NEW", "artist": "Tim Stafford", "title": "Typhoon" }
    ],
    "import": { "mode": "AUTO", "createChart": false }
  }
  ```

  - `chart` – what stays the same. Only `code` is required; it is the key. If the app knows the chart, its own
    description counts (a different `periodicity` is an error – probably the wrong file –, a different name a
    warning). If not, the chart can be **created from the file** (with `name`, `periodicity`, `source`; parser
    `IMPORT`, private playlist) – but only when asked to, so a typo in the code doesn't silently create a chart.
  - `edition` – this one list, all optional: `title` (otherwise generated), `chartDate` (with the chart code it
    identifies the edition), `releaseAt` (embargo), and – informational – `sourceUrl`, `retrievedAt`, `origin`.
  - `entries` – in list order. Only `artist` and `title` are required; without `rank` the position is the rank,
    and entries sharing a rank are tied.
  - `import` – an **instruction to the importer, not data**: `mode` says what happens if the edition already
    exists – `NEW` stop (default), `REPLACE` overwrite, `AUTO` nothing if identical, otherwise overwrite (safe
    to import the same file twice) – and `createChart` allows creating an unknown chart. It takes precedence
    over the import form. The export never writes it, so an exported file can always be imported again.

  JSON files are imported on the page *Import* (chart taken from the file) or on a chart's import page; every
  stored list can be downloaded in this format (list page → *download as JSON*), e.g. to correct it and import
  it again.
- **Output format** `chartlists.view/1` – the input plus what the pipeline added (release, top-N limit,
  movement, the Spotify track per entry); the common basis for all renderers (chart page, JSON for other
  websites). *Planned – see Ideas.*

Tests check that what the app writes matches the schemas (with the
[networknt json-schema-validator](https://github.com/networknt/json-schema-validator)).

## Sources

| Site | Parser (`CHART.PARSER`) | Charts | Playlists |
|---|---|---|---|
| Bluegrass Today | `BGT_CHART` (weekly layout with 8 columns, monthly layout with 4) | Weekly, Grassicana, Gospel, Monthly | private for now |
| Monitor Latino | `MONITOR_LATINO` (JSON embedded in the page) | Salsa RD, Bachata RD (annual running total) | private (no terms found) |
| Roots Music Report | `RMR_SONG_CHART` (one parser, the genre is in the URL) | Country, Folk, Blues, R&B; Acoustic/Soul/Classic Blues | private (terms: personal use) |

Adding a chart of an existing site only takes rows in `CHART`, `CHART_MUSIC_GENRE`, `SCHEDULED_TASK` and
`CHART_PLAYLIST` (one Flyway migration). A new site needs a parser.

Parser notes:
- **Bluegrass Today**: monthly charts are "posted" on the 1st for the previous month; the list date is the
  first day of that month.
- **Roots Music Report**: columns are found by their header. Shortened artist names ("Bronwyn") are
  completed from the link slug (`bronwyn-keith-hynes`) for the search.
- **Monitor Latino**: the table is rendered in the browser; the data is a JSON array in `var result = '…'`.
  The annual chart is a running total, so the list date is the end of the period ("al 30 de Noviembre")
  and every update becomes a new list. Equal ranks are ties. The year is part of the URL.

## Spotify accounts and playlists

- Several Spotify accounts can be connected. The **default account** is used for searching and for playlists
  not yet assigned to an account. **Restriction: each playlist belongs to exactly one account**; only that
  account can change it, everyone else follows it in Spotify.
- **Invitations**: the admin creates a one-time link (valid 48 hours). The invited person opens it, sees a
  short explanation, agrees on Spotify's own consent page and is done – no access to the app, and no
  passwords or tokens are ever exchanged. Access can be revoked at any time in Spotify under
  *Account → Manage apps*.
- Permissions requested: only reading and writing playlists
  (`playlist-read-private playlist-modify-private playlist-modify-public`).
- A playlist can be **moved** to another account (a new one is created there, the old one optionally removed)
  or an **existing playlist can be adopted** (after checking its owner; its name, description and content are
  then maintained by the app).
- A playlist can be **limited to the top N** of its chart (`CHART_PLAYLIST.MAX_RANK`, e.g. Top 20); songs tied
  at the border are included. Songs beyond the limit don't show up in the approval queue either.
- Tokens are stored encrypted (AES-256-GCM); the key exists only in the server's environment.
- I am currently using Spotify's **Development Mode**
  ([quota modes](https://developer.spotify.com/documentation/web-api/concepts/quota-modes)), which allows up to
  5 invited users per app, each added in the Spotify Developer Dashboard under *User Management*. The app owner
  needs Spotify Premium. Extended quota (more users) is only granted to registered businesses with a
  large user base, so a larger public offering would need a different setup.
- Spotify expires refresh tokens after about 6 months; the app shows when each account needs reconnecting.

## Schedule

Page **Tasks**: all scheduled tasks with next and last run, "run now" and enable/disable.

| Time (Europe/Zurich) | Task |
|---|---|
| daily 09:15 | scrape Bluegrass Today Weekly, Grassicana, Gospel, Monthly |
| daily 09:20–09:25 | scrape the other charts |
| daily 09:30 | search songs not searched yet (safety net) |
| daily 09:45 | write all playlists (safety net) |

A task's cron may hold several Spring cron expressions separated by `|`; the task runs at the earliest.
Scraping an unchanged chart stores nothing.

## Stack

Java 21, Spring Boot 3.4, Maven, Thymeleaf, Spring JDBC (`JdbcClient`), PostgreSQL 17, Flyway, jsoup.
Tests with JUnit 5 and Testcontainers. Deployed as Docker containers.

## Running the App 

### Requirements

- A server with Docker (any small Linux box is enough).
- A Spotify **Premium** account for the app owner and an app in the
  [Spotify Developer Dashboard](https://developer.spotify.com/dashboard) with the redirect URI
  `https://<your-host>/spotify/callback` (for local development also `http://127.0.0.1:8080/spotify/callback`).
- A way to reach the app over HTTPS **and an authenticating proxy in front of it** (the example below uses a
  Cloudflare Tunnel and Cloudflare Access).

### Configuration

Copy `.env.example` to `.env` and set:

| Variable | Purpose |
|---|---|
| `DB_*` | PostgreSQL connection and passwords |
| `SPOTIFY_CLIENT_ID`, `SPOTIFY_CLIENT_SECRET` | from the Spotify Developer Dashboard |
| `SPOTIFY_REDIRECT_URI` | `https://<your-host>/spotify/callback` |
| `SPOTIFY_TOKEN_KEY` | encryption key for tokens: `openssl rand -base64 32` – keep it, never change it |
| `SCHEDULER_ENABLED` | run tasks automatically: off by default, `true` in `docker-compose.nuc.yml` |
| `ALLOW_DELETE` | show "delete list" (development aid, default `true`) |

Never commit the `.env`.

### First steps in the app

1. *Spotify* → connect your own account (it becomes the default account).
2. *Tasks* → run the scrape tasks once, then go through the *Queue*.
3. In a list, "write playlist" – or assign the playlist to an invited account under
   *Spotify → Playlists and their accounts*.

### Local development

```bash
cp .env.example .env          # set values
docker compose up -d db
./bootstrap-local.sh          # create the app user (once)
docker compose up --build -d
```

Open http://127.0.0.1:8080 (use 127.0.0.1, not localhost, for the Spotify redirect). Alternatively start
the app from the IDE while the database runs in Docker (port 5432).

### My deployment for https://playlists.comprarli.com as an example

- GitHub Actions: tests on GitHub's runners for every pull request; deployment on a **self-hosted runner**
  (label `nuc2`) for every push to `main`, with `docker-compose.nuc.yml` and `/opt/chartlists/.env`.
- The app listens on `127.0.0.1:8083`; a **Cloudflare Tunnel** publishes it as `playlists.comprarli.com`.
- **Cloudflare Access** protects the whole app (allowed e-mail addresses, one-time PIN or Google login).
  Two paths are excluded with a *Bypass* policy, because invited people have no app access:
  `/invite` and `/spotify/callback`.
- The public repository uses a self-hosted runner: workflows from fork pull requests need approval,
  deployment never runs for pull requests.

## Data model

```
SITE ──1:n──► CHART (series, e.g. Weekly; PERIODICITY) ──n:m── MUSIC_GENRE
                └──1:n──► CHART_LIST (dated) ──1:n──► CHART_ENTRY
CHART_ENTRY ──n:1──► SEARCH_BASIS (fixed key, editable search terms)
                       ├──1:n──► CHART_ENTRY_SEARCH (per service) ──1:n──► CHART_ENTRY_SEARCH_RESULT
                       └──1:n──► SEARCH_MATCH (per service: what counts)
CHART ──1:n──► CHART_PLAYLIST (per service; owner account, top-N limit, last written)
MUSIC_SERVICE (streaming service: SPOTIFY) ──1:n──► CHART_ENTRY_SEARCH, SEARCH_MATCH, CHART_PLAYLIST
SPOTIFY_ACCOUNT (connected accounts, encrypted tokens) ◄──n:1── CHART_PLAYLIST.SPOTIFY_ACCOUNT_ID
SCHEDULED_TASK ──1:n──► TASK_RUN (run log)
```

- **Music services**: `MUSIC_SERVICE` lists the streaming services (code, name, track and playlist URL
  templates, enabled). Everything that depends on a service is stored per service: the searches and their
  results, the valid match of a song (`SEARCH_MATCH`) and the playlist of a chart (`CHART_PLAYLIST`).
  The charts, lists and songs themselves are service-independent. **Currently only Spotify is supported**:
  there is one service row (`SPOTIFY`), the API client is Spotify-specific (`SpotifyApi`), and so are the
  account table (`SPOTIFY_ACCOUNT`) and the playlist owner column (`CHART_PLAYLIST.SPOTIFY_ACCOUNT_ID`).
  A second service (e.g. Apple Music) would need its own client, account handling and matcher calls,
  but no change to charts and lists.

- `CHART_ENTRY`: typed core columns (`CURRENT_RANK`, `TIE`, `PREVIOUS_PERIOD_RANK`, `ARTIST`, `SONG_TITLE`,
  `LABEL`, `SONGWRITERS`, `PERIOD_SPINS`) plus `EXTRA` (JSONB) for source-specific fields. Known keys are
  described in `ExtraField`; the list view only shows columns that have values.
- `PERIODICITY`: `WEEKLY`, `MONTHLY`, `YEARLY` or `ONE_OFF` (a single list, named after the chart) –
  decides list titles, playlist names and column headers.
- `CHART_LIST.ORIGIN` (`SCRAPE` or `IMPORT`) and `CHART_LIST.RELEASE_AT` (embargo; empty = released).
- `SEARCH_MATCH` statuses:

  | Status | Meaning | In playlist |
  |---|---|---|
  | `AUTO` | sure match | ✔︎ |
  | `APPROVED` | candidate confirmed by hand | ✔︎ |
  | `MANUAL_LINK` | Spotify link pasted by hand | ✔︎ |
  | `OPEN` | no sure match → queue | – |
  | `ERROR` | only errors so far → queue, searched again | – |

  Rules: errors never overwrite a match; `AUTO` stays `AUTO` when a later search is only uncertain;
  the matcher never touches `APPROVED` or `MANUAL_LINK`.
- Naming: tables and columns in upper case with `_` (`ChartList` → `CHART_LIST`).

### Database migrations (Flyway)

[Flyway](https://flywaydb.org) owns the database schema and the reference data:

- Every change is a numbered SQL script in `src/main/resources/db/migration` (`V1__baseline.sql` …
  `V18__monitor_latino_bachata.sql`). At startup Flyway applies the scripts that are not yet in its history
  table (`flyway_schema_history`), in order; the app does not start if a migration fails.
- Not only tables: sites, charts, genres, scheduled tasks and playlist targets are inserted by migrations too,
  so **adding a chart or a source means adding a migration**. Applied scripts are never edited – a change is
  always a new script.
- Migrations run with a separate admin user that owns the schema (`DB_ADMIN_USER`); the app itself runs with a
  restricted user that may only read and write data (`DB_APP_USER`).
- The current version is shown on the home page (e.g. "18 – monitor latino bachata"); the CI smoke test after
  deployment checks it.

### Matching in detail

Searches run as a series and stop at the first sure hit:
1. `track:"title" artist:"artist"`
2. only if the artist contains "And": the same with "&"
3. `track:"title"` alone – the score checks the artist
4. title and artist as free text

Results of all attempts are merged and scored (60% title, 40% artist, year, penalties for live/karaoke
versions unless the chart title itself says "live"). Thresholds: sure ≥ 0.90, uncertain ≥ 0.60.

### Playlist writing in detail

- Content: valid matches of the **current** list in chart order, duplicates once.
- Description (plain text, max. 300 characters):
  `bluegrasstoday.com · <chart title> (<url>) · unofficial, generated automatically · 47 of 50 songs`
- Written only on change (new list or different tracks); a deleted playlist (404) is recreated.
- `IS_PUBLIC` applies only when a playlist is created; afterwards visibility is managed in Spotify.
- Spotify endpoints (since the February 2026 API changes): `POST /me/playlists`,
  `PUT /playlists/{id}/items`, `PUT /playlists/{id}`, `DELETE /me/library`.

## Tests

- `mvn test` – unit tests (parsers against fixtures), no Docker needed
- `mvn verify` – also the `*IT` integration tests with Testcontainers (Docker needed)

The fixtures in `src/test/resources/fixtures` are deliberately shortened copies of the chart pages.

## Versions

No `-SNAPSHOT`: every merge to `main` is deployed. Feature: middle number (`0.17.0`), fix: last (`0.17.1`).
The version is shown on the home page.

## Ideas

Ticked ideas are done; they stay here for the record.

- [x] **Top-N playlists**: a playlist can be limited to the top N of its chart (e.g. Top 20).
- [x] **Chart import from a meta format** (Excel/CSV): uploaded in the app, with a release time for embargoed
    charts.
- [ ] **Derived charts**: a year chart from the weekly data, a combined Bluegrass Today playlist, risers.
- [ ] **One-off playlists** for annual charts: frozen at year end ("Salsa RD 2026").
- [ ] **More sources** – each one checked first: publicly accessible, scraping allowed, how well the genre
    matches on Spotify.
- [ ] **Bilingual UI** (English/German).
- [ ] **Login**: a dedicated login.
- [ ] **Public read-only view** with login only for actions.
- [ ] **Multiple users and roles**, if there is real interest and it is feasible (costs etc.).
- [ ] **Apple Music** – to be investigated (playlist editing via the API is limited).
- [ ] **MusicBrainz/ISRC** as an objective song identity.
- [ ] **Two instances from one repository**: a personal instance (Personal tier app, family charts) and one for
    Bluegrass Today (their own Business tier app, only their charts). `main` keeps deploying to the personal
    instance; the Bluegrass Today instance gets only tagged releases (`v0.20.0`) via a second, tag-triggered
    deploy job. Tags rather than a long-lived release branch, so fixes never have to be applied twice.
    Own database, `.env` and hostname per instance; a later hand-over is just moving that instance.
- [ ] **Which charts an instance has**, in three stages:
    1. *Configuration filter*: e.g. `app.sites=BLUEGRASS_TODAY` or `*`; charts of other sites are disabled
       at startup. Enough for two instances.
    2. *Charts declared on the parser*: an annotation such as `@ChartSource(site = …, charts = { @ChartDef(…) })`
       describes a site and its charts next to its parser; at startup the app syncs them into the database,
       filtered by `app.sites`. Flyway stays responsible for the schema only.
    3. *One module (jar) per parser*: only worth it if third parties write parsers. Until then: one package
       per parser, so the step to modules stays mechanical.
- [x] **Chart page with play buttons**: rendered live from the current list and its matches (proof of concept).
- [x] **Input format** `chartlists.input/1` documented as a JSON schema, JSON import and export; charts can be
    created from a file (e.g. one-off lists).
- [ ] **Output format** `chartlists.view/1`: one model for all renderers, a JSON endpoint, the chart page
    based on it.
- [ ] **Templates per chart**: a chart can name its own template for the chart page, all built on the output
    format (the play-button part as a reusable fragment).
- [ ] **Chart entry tool**: compile a chart by hand in the app – start from last week's list, reorder by drag
    & drop, add and drop songs; last week's ranks and "NEW" fill in by themselves, and songs are matched on
    Spotify while typing (no queue). Produces the input format like every other source.
- [ ] **Chart page as a static file**: written at the same moments as the playlist, for hosting on another
    website (e.g. as a snippet for a chart page of the chart's publisher).

## License

[MIT](LICENSE) © 2026 Christoph Henrici. The chart data belongs to the respective websites; check each
source's terms before publishing playlists built from it.
