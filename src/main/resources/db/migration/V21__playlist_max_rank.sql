-- Limit a playlist to the top N of its chart (NULL = whole list). Entries tied at the border are included,
-- because tied entries share the same rank. Bluegrass Today asked for Top 20 (weekly) and Top 30 (monthly).
ALTER TABLE CHART_PLAYLIST ADD COLUMN MAX_RANK INTEGER CHECK (MAX_RANK > 0);

UPDATE CHART_PLAYLIST SET MAX_RANK = 20
 WHERE CHART_ID = (SELECT ID FROM CHART WHERE CODE = 'BGT_WEEKLY');
UPDATE CHART_PLAYLIST SET MAX_RANK = 30
 WHERE CHART_ID = (SELECT ID FROM CHART WHERE CODE = 'BGT_MONTHLY');
