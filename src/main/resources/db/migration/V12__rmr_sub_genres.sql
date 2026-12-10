-- Roots Music Report: Blues-Sub-Genres. Gleiches Layout wie die Genre-Charts, nur ohne Spalte "Sub Genre"
-- (der Parser verlangt sie nicht). URL-Muster: /charts/view/song/sub_genre/{name}/weekly

INSERT INTO CHART (CODE, NAME, URL, PARSER, MIN_ENTRIES, PERIODICITY, SITE_ID)
SELECT V.CODE, V.NAME, V.URL, 'RMR_SONG_CHART', 40, 'WEEKLY', S.ID
  FROM (VALUES
        ('RMR_ACOUSTIC_BLUES', 'RMR Acoustic Blues', 'https://www.rootsmusicreport.com/charts/view/song/sub_genre/acoustic-blues/weekly'),
        ('RMR_SOUL_BLUES',     'RMR Soul Blues',     'https://www.rootsmusicreport.com/charts/view/song/sub_genre/soul-blues/weekly'),
        ('RMR_CLASSIC_BLUES',  'RMR Classic Blues',  'https://www.rootsmusicreport.com/charts/view/song/sub_genre/classic-blues/weekly')
       ) AS V (CODE, NAME, URL)
 CROSS JOIN SITE S
 WHERE S.NAME = 'Roots Music Report';

INSERT INTO CHART_MUSIC_GENRE (CHART_ID, MUSIC_GENRE_ID)
SELECT C.ID, G.ID FROM CHART C JOIN MUSIC_GENRE G ON G.NAME = 'Blues'
 WHERE C.CODE IN ('RMR_ACOUSTIC_BLUES', 'RMR_SOUL_BLUES', 'RMR_CLASSIC_BLUES');

INSERT INTO SCHEDULED_TASK (CODE, NAME, TASK_TYPE, CHART_ID, CRON, ENABLED)
SELECT 'SCRAPE_' || C.CODE, 'Scrape ' || C.NAME, 'SCRAPE', C.ID, '0 20 9 * * *', true
  FROM CHART C
 WHERE C.CODE IN ('RMR_ACOUSTIC_BLUES', 'RMR_SOUL_BLUES', 'RMR_CLASSIC_BLUES');

INSERT INTO CHART_PLAYLIST (CHART_ID, MUSIC_SERVICE_ID, IS_PUBLIC)
SELECT C.ID, S.ID, false
  FROM CHART C CROSS JOIN MUSIC_SERVICE S
 WHERE C.CODE IN ('RMR_ACOUSTIC_BLUES', 'RMR_SOUL_BLUES', 'RMR_CLASSIC_BLUES') AND S.CODE = 'SPOTIFY';
