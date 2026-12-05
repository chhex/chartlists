-- Schritt 7: Playlist-Writer. Pro Chart und Dienst eine rollende Playlist; Inhalt, Name (mit Datum)
-- und Beschreibung werden ersetzt, sobald sich die aktuelle Liste oder ihre gueltigen Matches aendern.
-- Die Historie liegt in der App (CHART_LIST), nicht in Spotify.

ALTER TABLE MUSIC_SERVICE ADD COLUMN PLAYLIST_URL_TEMPLATE VARCHAR(300);
UPDATE MUSIC_SERVICE SET PLAYLIST_URL_TEMPLATE = 'https://open.spotify.com/playlist/{id}' WHERE CODE = 'SPOTIFY';

CREATE TABLE CHART_PLAYLIST (
    ID                  BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    CHART_ID            BIGINT       NOT NULL REFERENCES CHART (ID),
    MUSIC_SERVICE_ID    BIGINT       NOT NULL REFERENCES MUSIC_SERVICE (ID),
    EXTERNAL_ID         VARCHAR(100),                 -- Playlist-ID, leer bis zum ersten Schreiben
    IS_PUBLIC           BOOLEAN      NOT NULL DEFAULT true,
    ENABLED             BOOLEAN      NOT NULL DEFAULT true,
    LAST_CHART_LIST_ID  BIGINT REFERENCES CHART_LIST (ID) ON DELETE SET NULL,
    LAST_TRACK_IDS      TEXT,                         -- kommagetrennt, zur Erkennung von Aenderungen
    TRACK_COUNT         INT,
    LAST_WRITTEN_AT     TIMESTAMPTZ,
    CONSTRAINT UQ_CHART_PLAYLIST UNIQUE (CHART_ID, MUSIC_SERVICE_ID)
);

INSERT INTO CHART_PLAYLIST (CHART_ID, MUSIC_SERVICE_ID)
SELECT C.ID, S.ID FROM CHART C CROSS JOIN MUSIC_SERVICE S WHERE S.CODE = 'SPOTIFY';

-- Taeglich nach Scrapen (09:15) und Matching (09:30)
INSERT INTO SCHEDULED_TASK (CODE, NAME, TASK_TYPE, CHART_ID, CRON, ENABLED)
VALUES ('WRITE_SPOTIFY', 'Playlists Spotify schreiben', 'PLAYLIST', NULL, '0 45 9 * * *', true);

-- Schwellen sind kalibriert: Matching laeuft ab jetzt automatisch
UPDATE SCHEDULED_TASK SET ENABLED = true WHERE CODE = 'MATCH_SPOTIFY';
