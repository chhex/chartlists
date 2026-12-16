-- No more hourly checks of Bluegrass Today on Friday afternoons: back to one daily run at 09:15 Zurich.
-- The charts are posted on Friday morning Central Time (by 15:00 Zurich), so the Saturday 09:15 run
-- picks up the new edition. Several cron expressions per task (V16) remain possible.
UPDATE SCHEDULED_TASK
   SET CRON = '0 15 9 * * *'
 WHERE CODE IN ('SCRAPE_WEEKLY', 'SCRAPE_GRASSICANA', 'SCRAPE_GOSPEL');
