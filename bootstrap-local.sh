#!/bin/bash
# Legt lokal den App-User an - Credentials kommen aus .env.
# Voraussetzung: "docker compose up -d db" laeuft bereits.
# Auf NUC 2 macht das der Deploy-Job automatisch (idempotent).
#
# Nutzung:
#   ./bootstrap-local.sh
set -euo pipefail
cd "$(dirname "$0")"

if [ ! -f .env ]; then
    echo "Fehler: .env nicht gefunden. Erst 'cp .env.example .env' ausfuehren und Werte setzen."
    exit 1
fi

set -a
# shellcheck disable=SC1091
source .env
set +a

docker compose exec db sh -c \
    "PGHOST=localhost PGUSER=\$POSTGRES_USER PGPASSWORD=\$POSTGRES_PASSWORD PGDATABASE=\$POSTGRES_DB \
     APP_DB_USER='${DB_APP_USER}' APP_DB_PASSWORD='${DB_APP_PASSWORD}' \
     /scripts/bootstrap-app-user.sh"
