-- Lists can be imported from a spreadsheet (ORIGIN = 'IMPORT') with an embargo: RELEASE_AT.
-- Until then the list can be matched and checked in the queue, but no playlist shows it.
-- NULL = released right away (all scraped lists).
ALTER TABLE CHART_LIST ADD COLUMN RELEASE_AT TIMESTAMPTZ;

-- One-off chart that only gets its list by import (PARSER 'IMPORT' = no scraper, no scrape task).
-- PERIODICITY 'ONE_OFF': playlist and list are named after the chart, without a date.
INSERT INTO CHART (CODE, NAME, URL, PARSER, MIN_ENTRIES, PERIODICITY, SITE_ID)
SELECT 'BGT_TOP50_2026', 'Bluegrass Today Top 50 Songs of 2026', 'https://bluegrasstoday.com/',
       'IMPORT', 1, 'ONE_OFF', S.ID
  FROM SITE S WHERE S.NAME = 'Bluegrass Today';

INSERT INTO CHART_MUSIC_GENRE (CHART_ID, MUSIC_GENRE_ID)
SELECT C.ID, G.ID FROM CHART C JOIN MUSIC_GENRE G ON G.NAME = 'Bluegrass' WHERE C.CODE = 'BGT_TOP50_2026';

INSERT INTO CHART_PLAYLIST (CHART_ID, MUSIC_SERVICE_ID, IS_PUBLIC)
SELECT C.ID, S.ID, true
  FROM CHART C CROSS JOIN MUSIC_SERVICE S
 WHERE C.CODE = 'BGT_TOP50_2026' AND S.CODE = 'SPOTIFY';
