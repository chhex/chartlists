-- Schritt 5: Matcher (nur protokollieren, noch keine Bestaetigung).
--
-- SEARCH_BASIS: wiederverwendbare Basis der Suchen. Der Schluessel (KEY_*) wird aus dem
-- Chart normalisiert und bleibt fix - ueber ihn finden kuenftige CHART_ENTRYs dieselbe Basis.
-- Die Suchbegriffe (SEARCH_*) starten als bereinigte Form und koennen spaeter korrigiert werden.

CREATE TABLE MUSIC_SERVICE (
    ID                  BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    CODE                VARCHAR(20)  NOT NULL UNIQUE,      -- SPOTIFY | spaeter APPLE_MUSIC
    NAME                VARCHAR(100) NOT NULL,
    URL                 VARCHAR(300) NOT NULL,
    TRACK_URL_TEMPLATE  VARCHAR(300) NOT NULL,             -- {id} wird ersetzt
    ENABLED             BOOLEAN      NOT NULL DEFAULT true
);

INSERT INTO MUSIC_SERVICE (CODE, NAME, URL, TRACK_URL_TEMPLATE)
VALUES ('SPOTIFY', 'Spotify', 'https://open.spotify.com', 'https://open.spotify.com/track/{id}');

CREATE TABLE SEARCH_BASIS (
    ID             BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    KEY_ARTIST     VARCHAR(500) NOT NULL,     -- normalisiert, unveraenderlich
    KEY_TITLE      VARCHAR(500) NOT NULL,
    SEARCH_ARTIST  VARCHAR(500) NOT NULL,     -- womit gesucht wird, editierbar
    SEARCH_TITLE   VARCHAR(500) NOT NULL,
    CORRECTED      BOOLEAN      NOT NULL DEFAULT false,   -- Suchbegriffe von Hand angepasst
    FIRST_SEEN     DATE         NOT NULL,                 -- fruehestes Chart-Datum
    CREATED_AT     TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT UQ_SEARCH_BASIS_KEY UNIQUE (KEY_ARTIST, KEY_TITLE)
);

ALTER TABLE CHART_ENTRY ADD COLUMN SEARCH_BASIS_ID BIGINT REFERENCES SEARCH_BASIS (ID);
CREATE INDEX IX_CHART_ENTRY_SEARCH_BASIS ON CHART_ENTRY (SEARCH_BASIS_ID);

-- Ein Suchlauf fuer eine Suchbasis in einem Dienst
CREATE TABLE CHART_ENTRY_SEARCH (
    ID                   BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    SEARCH_BASIS_ID      BIGINT        NOT NULL REFERENCES SEARCH_BASIS (ID) ON DELETE CASCADE,
    MUSIC_SERVICE_ID     BIGINT        NOT NULL REFERENCES MUSIC_SERVICE (ID),
    SEARCH_TERM          VARCHAR(1000) NOT NULL,   -- Query, die das Resultat geliefert hat
    SEARCH_DATE          TIMESTAMPTZ   NOT NULL DEFAULT now(),
    SEARCH_RESULT_COUNT  INT           NOT NULL,
    BEST_MATCH_SCORE     NUMERIC(4,3),             -- null = nichts gefunden
    ERROR_MESSAGE        VARCHAR(1000)             -- z.B. HTTP 429; dann wird erneut gesucht
);
CREATE INDEX IX_SEARCH_BASIS_SERVICE_DATE ON CHART_ENTRY_SEARCH (SEARCH_BASIS_ID, MUSIC_SERVICE_ID, SEARCH_DATE DESC);

-- Die Treffer eines Suchlaufs, nach Score sortiert (RANK 1 = bester)
CREATE TABLE CHART_ENTRY_SEARCH_RESULT (
    ID                     BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    CHART_ENTRY_SEARCH_ID  BIGINT        NOT NULL REFERENCES CHART_ENTRY_SEARCH (ID) ON DELETE CASCADE,
    RANK                   INT           NOT NULL,
    SEARCH_SCORE           NUMERIC(4,3)  NOT NULL,
    EXTERNAL_ID            VARCHAR(100)  NOT NULL,   -- z.B. Spotify-Track-ID
    SONG_TITLE             VARCHAR(500)  NOT NULL,   -- wie der Dienst den Titel schreibt
    ARTISTS                VARCHAR(1000) NOT NULL,
    ALBUM                  VARCHAR(500),
    RELEASE_DATE           VARCHAR(10),              -- Spotify: "2026", "2026-05" oder "2026-05-14"
    ISRC                   VARCHAR(20),
    CONSTRAINT UQ_SEARCH_RESULT_RANK UNIQUE (CHART_ENTRY_SEARCH_ID, RANK)
);

-- Task: zuerst nur manuell (inaktiv), bis die Schwellen kalibriert sind
INSERT INTO SCHEDULED_TASK (CODE, NAME, TASK_TYPE, CHART_ID, CRON, ENABLED)
VALUES ('MATCH_SPOTIFY', 'Matching Spotify', 'MATCH', NULL, '0 30 9 * * *', false);
