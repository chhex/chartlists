-- Schritt 2: Quellen, Listen (ein Scrape-Lauf = eine Liste) und Eintraege.

CREATE TABLE source (
    id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    code        VARCHAR(50)  NOT NULL UNIQUE,      -- z.B. BGT_WEEKLY
    name        VARCHAR(200) NOT NULL,             -- Anzeigename, Basis fuer Listentitel
    url         VARCHAR(500) NOT NULL,
    parser      VARCHAR(50)  NOT NULL,             -- welcher ChartParser zustaendig ist
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE TABLE chart_list (
    id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    -- NULL erlaubt: spaeter kopierte/kombinierte Listen haben keine Quelle
    source_id   BIGINT REFERENCES source (id),
    origin      VARCHAR(20)  NOT NULL DEFAULT 'SCRAPE',  -- SCRAPE | spaeter COPY, COMBINED
    title       VARCHAR(300) NOT NULL,
    chart_date  DATE         NOT NULL,             -- Datum laut Quelle ("Posted ..."), nicht Laufzeit
    scraped_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    raw_html    TEXT,                              -- Original-HTML zum spaeteren Neu-Parsen
    -- Duplikat-Schutz: pro Quelle nur eine Liste je Chart-Datum
    CONSTRAINT uq_chart_list_source_date UNIQUE (source_id, chart_date)
);

CREATE TABLE list_entry (
    id             BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    chart_list_id  BIGINT       NOT NULL REFERENCES chart_list (id) ON DELETE CASCADE,
    list_position  INT          NOT NULL,          -- Reihenfolge in der Liste (1..n)
    rank_tw        INT,                            -- Rang diese Woche (bei Ties mehrfach gleich)
    tie            BOOLEAN      NOT NULL DEFAULT false,
    rank_lw        VARCHAR(10),                    -- roh: Zahl, *Zahl, D, R oder leer
    rank_2w        VARCHAR(10),
    artist         VARCHAR(500) NOT NULL,
    title          VARCHAR(500) NOT NULL,
    label          VARCHAR(300),
    songwriters    VARCHAR(1000),
    spins_tw       INT,
    spins_lw       INT,
    spins_2w       INT,
    spins_total    INT,
    CONSTRAINT uq_list_entry_position UNIQUE (chart_list_id, list_position)
);

CREATE INDEX ix_chart_list_source_date ON chart_list (source_id, chart_date DESC);

INSERT INTO source (code, name, url, parser)
VALUES ('BGT_WEEKLY', 'Bluegrass Today Weekly', 'https://bluegrasstoday.com/chart/', 'BGT_CHART');
