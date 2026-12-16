-- Bluegrass Today becomes the official partner for bluegrass: remove the other bluegrass charts
-- (Bluegrass Unlimited Top 30 and Roots Music Report Bluegrass) together with their history.
-- Search bases and matches stay: they are shared by song, not by chart.
-- The Spotify playlists themselves are not touched here; delete them by hand in Spotify.

DELETE FROM CHART_PLAYLIST
 WHERE CHART_ID IN (SELECT ID FROM CHART WHERE CODE IN ('BU_TOP30', 'RMR_BLUEGRASS'));

DELETE FROM SCHEDULED_TASK          -- task_run rows go with it (ON DELETE CASCADE)
 WHERE CHART_ID IN (SELECT ID FROM CHART WHERE CODE IN ('BU_TOP30', 'RMR_BLUEGRASS'));

DELETE FROM CHART_LIST              -- entries go with it; task_run.chart_list_id is set to NULL
 WHERE CHART_ID IN (SELECT ID FROM CHART WHERE CODE IN ('BU_TOP30', 'RMR_BLUEGRASS'));

DELETE FROM CHART                   -- chart_music_genre goes with it
 WHERE CODE IN ('BU_TOP30', 'RMR_BLUEGRASS');

DELETE FROM SITE
 WHERE NAME = 'Bluegrass Unlimited'
   AND NOT EXISTS (SELECT 1 FROM CHART C WHERE C.SITE_ID = SITE.ID);
