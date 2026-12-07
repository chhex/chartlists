-- Zweiter Anbieter: Roots Music Report. Ein Parser (RMR_SONG_CHART) fuer alle Genres -
-- die URL pro Chart bestimmt das Genre. Playlists privat (deren Terms: persoenliche, nicht-kommerzielle Nutzung).

INSERT INTO SITE (NAME, URL) VALUES ('Roots Music Report', 'https://www.rootsmusicreport.com');

INSERT INTO MUSIC_GENRE (NAME) VALUES ('Country'), ('Folk'), ('Blues')
ON CONFLICT (NAME) DO NOTHING;

INSERT INTO CHART (CODE, NAME, URL, PARSER, MIN_ENTRIES, PERIODICITY, SITE_ID)
SELECT V.CODE, V.NAME, V.URL, 'RMR_SONG_CHART', 40, 'WEEKLY', S.ID
  FROM (VALUES
        ('RMR_BLUEGRASS', 'RMR Bluegrass', 'https://www.rootsmusicreport.com/charts/view/song/genre/bluegrass/weekly'),
        ('RMR_COUNTRY',   'RMR Country',   'https://www.rootsmusicreport.com/charts/view/song/genre/country/weekly'),
        ('RMR_FOLK',      'RMR Folk',      'https://www.rootsmusicreport.com/charts/view/song/genre/folk/weekly'),
        ('RMR_BLUES',     'RMR Blues',     'https://www.rootsmusicreport.com/charts/view/song/genre/blues/weekly')
       ) AS V (CODE, NAME, URL)
 CROSS JOIN SITE S
 WHERE S.NAME = 'Roots Music Report';

INSERT INTO CHART_MUSIC_GENRE (CHART_ID, MUSIC_GENRE_ID)
SELECT C.ID, G.ID
  FROM CHART C
  JOIN MUSIC_GENRE G ON G.NAME = CASE C.CODE
                                     WHEN 'RMR_BLUEGRASS' THEN 'Bluegrass'
                                     WHEN 'RMR_COUNTRY'   THEN 'Country'
                                     WHEN 'RMR_FOLK'      THEN 'Folk'
                                     WHEN 'RMR_BLUES'     THEN 'Blues'
                                 END
 WHERE C.CODE LIKE 'RMR\_%';

-- Scrapen taeglich 09:20 (nach Bluegrass Today 09:15, vor Matching 09:30 und Schreiben 09:45)
INSERT INTO SCHEDULED_TASK (CODE, NAME, TASK_TYPE, CHART_ID, CRON, ENABLED)
SELECT 'SCRAPE_' || C.CODE, 'Scrape ' || C.NAME, 'SCRAPE', C.ID, '0 20 9 * * *', true
  FROM CHART C
 WHERE C.CODE LIKE 'RMR\_%';

-- Rollende Spotify-Playlists, privat angelegt
INSERT INTO CHART_PLAYLIST (CHART_ID, MUSIC_SERVICE_ID, IS_PUBLIC)
SELECT C.ID, S.ID, false
  FROM CHART C CROSS JOIN MUSIC_SERVICE S
 WHERE C.CODE LIKE 'RMR\_%' AND S.CODE = 'SPOTIFY';
