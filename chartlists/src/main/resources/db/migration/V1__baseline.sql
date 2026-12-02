-- Baseline fuer Schritt 1 (Skelett + Deployment).
-- Bewusst noch keine Tabellen: Die ersten echten Tabellen (source,
-- chart_list, list_entry) kommen mit V2 in Schritt 2 (erster Scraper).
-- Diese Migration stellt nur sicher, dass Flyway mit dem Admin-User laeuft
-- und die Statusseite eine Flyway-Version anzeigen kann.
SELECT 1;
