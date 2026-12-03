-- Schritt 4: verbundenes Spotify-Konto (genau eines: das Ziel-Konto fuer die Playlists).
-- Der Refresh-Token erlaubt dem Scheduler, ohne Browser-Session neue Access-Tokens zu holen.
-- Hinweis: Tokens liegen unverschluesselt in der DB (Hobby-Setup, DB ohne offenen Port).

CREATE TABLE spotify_account (
    id                 INT          PRIMARY KEY DEFAULT 1 CHECK (id = 1),  -- Einzeiler
    spotify_user_id    VARCHAR(100) NOT NULL,
    display_name       VARCHAR(300),
    scopes             VARCHAR(500),
    refresh_token      TEXT         NOT NULL,
    access_token       TEXT,
    access_expires_at  TIMESTAMPTZ,
    connected_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),   -- Basis fuer "neu verbinden nach 6 Monaten"
    updated_at         TIMESTAMPTZ  NOT NULL DEFAULT now()
);
