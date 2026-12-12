-- Friday schedule: Bluegrass Today publishes its charts on Friday. Besides the daily 09:15 run, scrape
-- every hour on Friday 12:05–23:05 (Zurich). An unchanged list costs one request and stores nothing.
-- A new list is matched and its playlist written right away (TaskRunner), so the playlists are current
-- within about an hour of publication.
-- Several cron expressions in one task are separated by "|".

UPDATE SCHEDULED_TASK
   SET CRON = '0 15 9 * * * | 0 5 12-23 * * FRI'
 WHERE CODE IN ('SCRAPE_WEEKLY', 'SCRAPE_GRASSICANA', 'SCRAPE_GOSPEL');
