#!/bin/sh
# Prepares the place for the medical practice's own records in the existing PostgreSQL: a user "ehr" and a schema "ehr"
# that belongs to it. Runs each time the stack starts, so it also works on a database that is already in use. It never
# touches HAPI's tables, and the user "ehr" has no rights on them. The facade creates the tables itself.
# Without EHR_DB_PASSWORD it does nothing: the practice's seat stays off.
set -eu
if [ -z "${EHR_DB_PASSWORD:-}" ]; then
  echo "EHR_DB_PASSWORD is not set: the medical practice's records stay off."
  exit 0
fi
psql -v ON_ERROR_STOP=1 -q <<'SQL'
\getenv password EHR_DB_PASSWORD
SELECT 'CREATE ROLE ehr LOGIN' WHERE NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'ehr') \gexec
ALTER ROLE ehr LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE CONNECTION LIMIT 10 PASSWORD :'password';
CREATE SCHEMA IF NOT EXISTS ehr AUTHORIZATION ehr;
REVOKE CREATE ON SCHEMA public FROM PUBLIC;
SQL
echo "The schema and the user \"ehr\" are ready."
