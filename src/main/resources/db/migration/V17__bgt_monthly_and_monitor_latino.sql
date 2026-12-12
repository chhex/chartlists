-- 1) Bluegrass Today Monthly Airplay Chart: same page layout as the weekly charts, but 4 columns
--    (LM, rank, artist/title, total spins). Posted on the 1st for the previous month.
--    Private playlist for now; planned to be adopted into Bluegrass Today's own monthly playlist.
INSERT INTO CHART (CODE, NAME, URL, PARSER, MIN_ENTRIES, PERIODICITY, SITE_ID)
SELECT 'BGT_MONTHLY', 'Bluegrass Today Monthly', 'https://bluegrasstoday.com/monthly-chart/',
       'BGT_CHART', 25, 'MONTHLY', S.ID
  FROM SITE S WHERE S.NAME = 'Bluegrass Today';

INSERT INTO CHART_MUSIC_GENRE (CHART_ID, MUSIC_GENRE_ID)
SELECT C.ID, G.ID FROM CHART C JOIN MUSIC_GENRE G ON G.NAME = 'Bluegrass' WHERE C.CODE = 'BGT_MONTHLY';

INSERT INTO SCHEDULED_TASK (CODE, NAME, TASK_TYPE, CHART_ID, CRON, ENABLED)
SELECT 'SCRAPE_BGT_MONTHLY', 'Scrape Bluegrass Today Monthly', 'SCRAPE', C.ID, '0 15 9 * * *', true
  FROM CHART C WHERE C.CODE = 'BGT_MONTHLY';

INSERT INTO CHART_PLAYLIST (CHART_ID, MUSIC_SERVICE_ID, IS_PUBLIC)
SELECT C.ID, S.ID, false
  FROM CHART C CROSS JOIN MUSIC_SERVICE S
 WHERE C.CODE = 'BGT_MONTHLY' AND S.CODE = 'SPOTIFY';

-- 2) Monitor Latino: Salsa, Dominican Republic, annual running total (Top 100, ties -> ~106 entries).
--    Updated during the year; the list date is the end of the period, so every update is a new list.
--    No terms of use found on the page -> private playlist. The URL contains the year (2026).
INSERT INTO SITE (NAME, URL) VALUES ('Monitor Latino', 'https://charts.monitorlatino.com');

INSERT INTO MUSIC_GENRE (NAME) VALUES ('Salsa')
ON CONFLICT (NAME) DO NOTHING;

INSERT INTO CHART (CODE, NAME, URL, PARSER, MIN_ENTRIES, PERIODICITY, SITE_ID)
SELECT 'ML_SALSA_RD_YEAR', 'Monitor Latino Salsa RD',
       'https://charts.monitorlatino.com/top100/anual/2026/RD/Salsa/charts-las-mejores-canciones-por-pa%C3%ADs/Impresiones',
       'MONITOR_LATINO', 80, 'YEARLY', S.ID
  FROM SITE S WHERE S.NAME = 'Monitor Latino';

INSERT INTO CHART_MUSIC_GENRE (CHART_ID, MUSIC_GENRE_ID)
SELECT C.ID, G.ID FROM CHART C JOIN MUSIC_GENRE G ON G.NAME = 'Salsa' WHERE C.CODE = 'ML_SALSA_RD_YEAR';

INSERT INTO SCHEDULED_TASK (CODE, NAME, TASK_TYPE, CHART_ID, CRON, ENABLED)
SELECT 'SCRAPE_ML_SALSA_RD_YEAR', 'Scrape Monitor Latino Salsa RD', 'SCRAPE', C.ID, '0 25 9 * * *', true
  FROM CHART C WHERE C.CODE = 'ML_SALSA_RD_YEAR';

INSERT INTO CHART_PLAYLIST (CHART_ID, MUSIC_SERVICE_ID, IS_PUBLIC)
SELECT C.ID, S.ID, false
  FROM CHART C CROSS JOIN MUSIC_SERVICE S
 WHERE C.CODE = 'ML_SALSA_RD_YEAR' AND S.CODE = 'SPOTIFY';
