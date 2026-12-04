-- Refactoring: Namen ans Datenmodell angleichen (Site -> Chart -> ChartList -> ChartEntry),
-- neu SITE, MUSIC_GENRE und PERIODICITY. Keine neue Funktion.
--
-- Konvention: Modellnamen in Grossbuchstaben mit "_" an Wortgrenzen (ChartList -> CHART_LIST).
-- Postgres speichert ungequotete Namen klein; Abfragen funktionieren in beiden Schreibweisen.

-- ---------------------------------------------------------------------------
-- SITE: Website, die Charts anbietet
-- ---------------------------------------------------------------------------
CREATE TABLE SITE (
    ID          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    NAME        VARCHAR(200) NOT NULL UNIQUE,
    URL         VARCHAR(500) NOT NULL,
    CREATED_AT  TIMESTAMPTZ  NOT NULL DEFAULT now()
);

INSERT INTO SITE (NAME, URL) VALUES ('Bluegrass Today', 'https://bluegrasstoday.com');

-- ---------------------------------------------------------------------------
-- SOURCE -> CHART (eine Chart-Reihe: Weekly, Grassicana, Gospel)
-- ---------------------------------------------------------------------------
ALTER TABLE SOURCE RENAME TO CHART;
ALTER TABLE CHART RENAME CONSTRAINT source_pkey TO chart_pkey;
ALTER TABLE CHART RENAME CONSTRAINT source_code_key TO chart_code_key;

ALTER TABLE CHART ADD COLUMN SITE_ID BIGINT REFERENCES SITE (ID);
UPDATE CHART SET SITE_ID = (SELECT ID FROM SITE WHERE NAME = 'Bluegrass Today');
ALTER TABLE CHART ALTER COLUMN SITE_ID SET NOT NULL;

-- WEEKLY | MONTHLY (die Monatscharts von Bluegrass Today gibt es auch)
ALTER TABLE CHART ADD COLUMN PERIODICITY VARCHAR(20) NOT NULL DEFAULT 'WEEKLY';

-- ---------------------------------------------------------------------------
-- MUSIC_GENRE und Zuordnung Chart <-> Genre (n:m)
-- ---------------------------------------------------------------------------
CREATE TABLE MUSIC_GENRE (
    ID    BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    NAME  VARCHAR(100) NOT NULL UNIQUE
);

INSERT INTO MUSIC_GENRE (NAME) VALUES ('Bluegrass'), ('Americana'), ('Gospel');

CREATE TABLE CHART_MUSIC_GENRE (
    CHART_ID        BIGINT NOT NULL REFERENCES CHART (ID) ON DELETE CASCADE,
    MUSIC_GENRE_ID  BIGINT NOT NULL REFERENCES MUSIC_GENRE (ID),
    PRIMARY KEY (CHART_ID, MUSIC_GENRE_ID)
);

-- Weekly: Bluegrass; Grassicana: Bluegrass + Americana; Gospel: Bluegrass + Gospel
INSERT INTO CHART_MUSIC_GENRE (CHART_ID, MUSIC_GENRE_ID)
SELECT c.ID, g.ID
  FROM CHART c
  JOIN MUSIC_GENRE g ON
       (c.CODE = 'BGT_WEEKLY'     AND g.NAME = 'Bluegrass')
    OR (c.CODE = 'BGT_GRASSICANA' AND g.NAME IN ('Bluegrass', 'Americana'))
    OR (c.CODE = 'BGT_GOSPEL'     AND g.NAME IN ('Bluegrass', 'Gospel'));

-- ---------------------------------------------------------------------------
-- CHART_LIST: SOURCE_ID -> CHART_ID
-- ---------------------------------------------------------------------------
ALTER TABLE CHART_LIST RENAME COLUMN SOURCE_ID TO CHART_ID;
ALTER TABLE CHART_LIST RENAME CONSTRAINT uq_chart_list_source_date TO uq_chart_list_chart_date;
ALTER TABLE CHART_LIST RENAME CONSTRAINT chart_list_source_id_fkey TO chart_list_chart_id_fkey;
ALTER INDEX ix_chart_list_source_date RENAME TO ix_chart_list_chart_date;

-- ---------------------------------------------------------------------------
-- LIST_ENTRY -> CHART_ENTRY, Spalten nach Modell
-- ---------------------------------------------------------------------------
ALTER TABLE LIST_ENTRY RENAME TO CHART_ENTRY;
ALTER TABLE CHART_ENTRY RENAME CONSTRAINT list_entry_pkey TO chart_entry_pkey;
ALTER TABLE CHART_ENTRY RENAME CONSTRAINT list_entry_chart_list_id_fkey TO chart_entry_chart_list_id_fkey;
ALTER TABLE CHART_ENTRY RENAME CONSTRAINT uq_list_entry_position TO uq_chart_entry_position;

ALTER TABLE CHART_ENTRY RENAME COLUMN TITLE   TO SONG_TITLE;
ALTER TABLE CHART_ENTRY RENAME COLUMN RANK_TW TO CURRENT_RANK;
ALTER TABLE CHART_ENTRY RENAME COLUMN RANK_LW TO LAST_WEEK_RANK;
ALTER TABLE CHART_ENTRY RENAME COLUMN RANK_2W TO TWO_WEEKS_AGO_RANK;

-- ---------------------------------------------------------------------------
-- SCHEDULED_TASK: SOURCE_ID -> CHART_ID
-- ---------------------------------------------------------------------------
ALTER TABLE SCHEDULED_TASK RENAME COLUMN SOURCE_ID TO CHART_ID;
ALTER TABLE SCHEDULED_TASK RENAME CONSTRAINT scheduled_task_source_id_fkey TO scheduled_task_chart_id_fkey;
