-- Schritt 6a: SEARCH_MATCH - der gueltige Entscheid pro Suchbasis und Dienst.
--
-- Eine Zeile entsteht mit der ersten Suche und wird danach nur noch geaendert (Status-Modell):
--   AUTO         sicherer Treffer (Score >= Schwelle), vom Matcher uebernommen
--   APPROVED     Kandidat von Hand bestaetigt          } der Matcher
--   MANUAL_LINK  Spotify-Link von Hand eingefuegt      } laesst diese nie los
--   OPEN         kein sicherer Treffer, wartet in der Queue
--   ERROR        bisher nur fehlgeschlagene Suchen, wartet in der Queue
-- Die Rueckverfolgung zur Liste laeuft ueber CHART_LIST -> CHART_ENTRY -> SEARCH_BASIS.

CREATE TABLE SEARCH_MATCH (
    ID                            BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    SEARCH_BASIS_ID               BIGINT       NOT NULL REFERENCES SEARCH_BASIS (ID) ON DELETE CASCADE,
    MUSIC_SERVICE_ID              BIGINT       NOT NULL REFERENCES MUSIC_SERVICE (ID),
    STATUS                        VARCHAR(20)  NOT NULL,
    EXTERNAL_ID                   VARCHAR(100),             -- z.B. Spotify-Track-ID
    CHART_ENTRY_SEARCH_RESULT_ID  BIGINT REFERENCES CHART_ENTRY_SEARCH_RESULT (ID) ON DELETE SET NULL,
    STATUS_AT                     TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT UQ_SEARCH_MATCH UNIQUE (SEARCH_BASIS_ID, MUSIC_SERVICE_ID),
    CONSTRAINT CK_SEARCH_MATCH_STATUS CHECK (STATUS IN ('AUTO', 'APPROVED', 'MANUAL_LINK', 'OPEN', 'ERROR')),
    -- gueltige Status haben eine Track-ID, offene/fehlerhafte keine
    CONSTRAINT CK_SEARCH_MATCH_EXTERNAL_ID CHECK (
        (STATUS IN ('AUTO', 'APPROVED', 'MANUAL_LINK')) = (EXTERNAL_ID IS NOT NULL))
);
CREATE INDEX IX_SEARCH_MATCH_STATUS ON SEARCH_MATCH (MUSIC_SERVICE_ID, STATUS);

-- Bestehende Suchen uebernehmen (Schwelle "sicher" = 0.90 wie app.match.threshold-sure):
-- massgebend ist die juengste Suche ohne Fehler; gibt es keine, dann ERROR.
INSERT INTO SEARCH_MATCH (SEARCH_BASIS_ID, MUSIC_SERVICE_ID, STATUS, EXTERNAL_ID, CHART_ENTRY_SEARCH_RESULT_ID)
SELECT B.SEARCH_BASIS_ID, B.MUSIC_SERVICE_ID,
       CASE WHEN OK.ID IS NULL THEN 'ERROR'
            WHEN OK.BEST_MATCH_SCORE >= 0.90 THEN 'AUTO'
            ELSE 'OPEN' END,
       CASE WHEN OK.BEST_MATCH_SCORE >= 0.90 THEN R.EXTERNAL_ID END,
       CASE WHEN OK.BEST_MATCH_SCORE >= 0.90 THEN R.ID END
  FROM (SELECT DISTINCT SEARCH_BASIS_ID, MUSIC_SERVICE_ID FROM CHART_ENTRY_SEARCH) B
  LEFT JOIN LATERAL (
        SELECT S.ID, S.BEST_MATCH_SCORE
          FROM CHART_ENTRY_SEARCH S
         WHERE S.SEARCH_BASIS_ID = B.SEARCH_BASIS_ID AND S.MUSIC_SERVICE_ID = B.MUSIC_SERVICE_ID
           AND S.ERROR_MESSAGE IS NULL
         ORDER BY S.SEARCH_DATE DESC, S.ID DESC
         LIMIT 1) OK ON true
  LEFT JOIN CHART_ENTRY_SEARCH_RESULT R ON R.CHART_ENTRY_SEARCH_ID = OK.ID AND R.RANK = 1;
