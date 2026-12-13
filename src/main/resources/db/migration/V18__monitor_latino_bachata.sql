-- Monitor Latino: Bachata, Dominican Republic, annual running total (Top 100). Same page and parser as
-- Salsa (V17); private playlist (no terms of use found). The URL contains the year (2026).
INSERT INTO MUSIC_GENRE (NAME) VALUES ('Bachata')
ON CONFLICT (NAME) DO NOTHING;

INSERT INTO CHART (CODE, NAME, URL, PARSER, MIN_ENTRIES, PERIODICITY, SITE_ID)
SELECT 'ML_BACHATA_RD_YEAR', 'Monitor Latino Bachata RD',
       'https://charts.monitorlatino.com/top100/anual/2026/RD/Bachata/charts-las-mejores-canciones-por-pa%C3%ADs/Impresiones',
       'MONITOR_LATINO', 80, 'YEARLY', S.ID
  FROM SITE S WHERE S.NAME = 'Monitor Latino';

INSERT INTO CHART_MUSIC_GENRE (CHART_ID, MUSIC_GENRE_ID)
SELECT C.ID, G.ID FROM CHART C JOIN MUSIC_GENRE G ON G.NAME = 'Bachata' WHERE C.CODE = 'ML_BACHATA_RD_YEAR';

INSERT INTO SCHEDULED_TASK (CODE, NAME, TASK_TYPE, CHART_ID, CRON, ENABLED)
SELECT 'SCRAPE_ML_BACHATA_RD_YEAR', 'Scrape Monitor Latino Bachata RD', 'SCRAPE', C.ID, '0 25 9 * * *', true
  FROM CHART C WHERE C.CODE = 'ML_BACHATA_RD_YEAR';

INSERT INTO CHART_PLAYLIST (CHART_ID, MUSIC_SERVICE_ID, IS_PUBLIC)
SELECT C.ID, S.ID, false
  FROM CHART C CROSS JOIN MUSIC_SERVICE S
 WHERE C.CODE = 'ML_BACHATA_RD_YEAR' AND S.CODE = 'SPOTIFY';
