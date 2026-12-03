-- Schritt 3: weitere Quellen, Mindestanzahl pro Quelle, geplante Tasks und Laufprotokoll.

-- Plausibilitaets-Check pro Quelle statt global (Gospel hat nur eine Top 5).
ALTER TABLE source ADD COLUMN min_entries INT NOT NULL DEFAULT 20;

INSERT INTO source (code, name, url, parser, min_entries) VALUES
    ('BGT_GRASSICANA', 'Bluegrass Today Grassicana',
     'https://bluegrasstoday.com/grassicana-weekly-airplay-chart/', 'BGT_CHART', 10),
    ('BGT_GOSPEL', 'Bluegrass Today Gospel',
     'https://bluegrasstoday.com/gospel-weekly-airplay-chart/', 'BGT_CHART', 3);

-- Geplante Tasks. Bewusst eigene Tabelle (nicht Spalten in source):
-- spaeter kommen Tasks ohne Quelle dazu (Matching, Playlists aktualisieren).
CREATE TABLE scheduled_task (
    id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    code        VARCHAR(50)  NOT NULL UNIQUE,
    name        VARCHAR(200) NOT NULL,
    task_type   VARCHAR(30)  NOT NULL,              -- SCRAPE | spaeter MATCH, PLAYLIST
    source_id   BIGINT REFERENCES source (id),      -- nur fuer quellenbezogene Tasks
    cron        VARCHAR(100) NOT NULL,              -- Spring-Cron (6 Felder), Zeitzone Europe/Zurich
    enabled     BOOLEAN      NOT NULL DEFAULT true,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now()
);

-- Protokoll aller Laeufe, geplant oder manuell.
CREATE TABLE task_run (
    id             BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    task_id        BIGINT       NOT NULL REFERENCES scheduled_task (id) ON DELETE CASCADE,
    trigger_type   VARCHAR(20)  NOT NULL,           -- SCHEDULED | MANUAL
    started_at     TIMESTAMPTZ  NOT NULL DEFAULT now(),
    finished_at    TIMESTAMPTZ,
    outcome        VARCHAR(20),                     -- CREATED | ALREADY_EXISTS | FAILED (null = laeuft)
    message        VARCHAR(2000),
    chart_list_id  BIGINT REFERENCES chart_list (id) ON DELETE SET NULL
);

CREATE INDEX ix_task_run_task_started ON task_run (task_id, started_at DESC);

-- Taeglich 09:15 Zuercher Zeit; dank Duplikat-Schutz schadet ein Lauf ohne neue Daten nicht.
INSERT INTO scheduled_task (code, name, task_type, source_id, cron) VALUES
    ('SCRAPE_WEEKLY',     'Scrape Weekly',     'SCRAPE', (SELECT id FROM source WHERE code = 'BGT_WEEKLY'),     '0 15 9 * * *'),
    ('SCRAPE_GRASSICANA', 'Scrape Grassicana', 'SCRAPE', (SELECT id FROM source WHERE code = 'BGT_GRASSICANA'), '0 15 9 * * *'),
    ('SCRAPE_GOSPEL',     'Scrape Gospel',     'SCRAPE', (SELECT id FROM source WHERE code = 'BGT_GOSPEL'),     '0 15 9 * * *');
