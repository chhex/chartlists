-- Dritter Anbieter: Bluegrass Unlimited (National Bluegrass Survey, Top 30 Songs, monatlich).
-- Veroeffentlicht auf bluegrasscountry.org; der Anbieter in der Navigation ist die Zeitschrift.
-- Keine Nutzungsbedingungen auf der Seite gefunden -> Playlist vorerst privat.

INSERT INTO SITE (NAME, URL) VALUES ('Bluegrass Unlimited', 'https://www.bluegrassunlimited.com');

INSERT INTO CHART (CODE, NAME, URL, PARSER, MIN_ENTRIES, PERIODICITY, SITE_ID)
SELECT 'BU_TOP30', 'Bluegrass Unlimited Top 30', 'https://bluegrasscountry.org/bluegrass-unlimited-top-30/',
       'BU_TOP30', 25, 'MONTHLY', S.ID
  FROM SITE S WHERE S.NAME = 'Bluegrass Unlimited';

INSERT INTO CHART_MUSIC_GENRE (CHART_ID, MUSIC_GENRE_ID)
SELECT C.ID, G.ID FROM CHART C JOIN MUSIC_GENRE G ON G.NAME = 'Bluegrass' WHERE C.CODE = 'BU_TOP30';

-- Monatlich, aber taeglich pruefen: eine neue Liste entsteht erst, wenn ein neuer Monat erscheint
INSERT INTO SCHEDULED_TASK (CODE, NAME, TASK_TYPE, CHART_ID, CRON, ENABLED)
SELECT 'SCRAPE_BU_TOP30', 'Scrape Bluegrass Unlimited Top 30', 'SCRAPE', C.ID, '0 20 9 * * *', true
  FROM CHART C WHERE C.CODE = 'BU_TOP30';

INSERT INTO CHART_PLAYLIST (CHART_ID, MUSIC_SERVICE_ID, IS_PUBLIC)
SELECT C.ID, S.ID, false
  FROM CHART C CROSS JOIN MUSIC_SERVICE S
 WHERE C.CODE = 'BU_TOP30' AND S.CODE = 'SPOTIFY';
