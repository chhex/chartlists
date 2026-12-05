-- Schritt 6b: Approval-Queue.
-- "Diese Woche nicht": markiert die Eintraege der aktuellen Listen; der Song verschwindet aus der Queue.
-- Kein Gedaechtnis: in der naechsten Woche ist es ein neuer Eintrag, der Song erscheint wieder.
ALTER TABLE CHART_ENTRY ADD COLUMN SKIPPED_AT TIMESTAMPTZ;
