-- Modell fuer weitere Quellen oeffnen (reiner Umbau, keine neue Quelle).
-- CHART_ENTRY: typisierte Kernspalten fuer alles, womit gerechnet/sortiert wird,
-- quellspezifische Anzeigefelder in EXTRA (JSONB).

-- Vorperiode statt "letzte Woche": bei Monats-Charts ist es der Vormonat (roh: Zahl, *Zahl, D, R, NEW ...)
ALTER TABLE CHART_ENTRY RENAME COLUMN LAST_WEEK_RANK TO PREVIOUS_PERIOD_RANK;
-- Spins dieser Periode (Woche/Monat) - bleibt typisiert, abgeleitete Charts rechnen damit
ALTER TABLE CHART_ENTRY RENAME COLUMN SPINS_TW TO PERIOD_SPINS;

ALTER TABLE CHART_ENTRY ADD COLUMN EXTRA JSONB NOT NULL DEFAULT '{}'::jsonb;

-- Bluegrass-Today-spezifische Spalten nach EXTRA (nur gesetzte Werte)
UPDATE CHART_ENTRY
   SET EXTRA = jsonb_strip_nulls(jsonb_build_object(
           'twoWeeksAgoRank', TWO_WEEKS_AGO_RANK,
           'spinsLw',         SPINS_LW,
           'spins2w',         SPINS_2W,
           'spinsTotal',      SPINS_TOTAL));

ALTER TABLE CHART_ENTRY DROP COLUMN TWO_WEEKS_AGO_RANK;
ALTER TABLE CHART_ENTRY DROP COLUMN SPINS_LW;
ALTER TABLE CHART_ENTRY DROP COLUMN SPINS_2W;
ALTER TABLE CHART_ENTRY DROP COLUMN SPINS_TOTAL;
