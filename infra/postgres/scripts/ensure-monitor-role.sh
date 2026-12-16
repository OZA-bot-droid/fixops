#!/usr/bin/env bash
# Compose one-shot provisioning; never mount PGDATA or share admin credentials with monitoring.
set -Eeuo pipefail
if [[ -z "${MONITOR_PG_PASSWORD:-}" ]]; then
  echo '[FixOps] Monitoring password unset; SQL monitoring will remain UNKNOWN.'
  exit 0
fi
if [[ "$MONITOR_PG_PASSWORD" == REPLACE_* ]]; then
  echo '[FixOps] Replace monitoring password placeholder before provisioning.' >&2
  exit 1
fi
: "${POSTGRES_PASSWORD:?PostgreSQL administrator credential required}"
export PGHOST=postgres PGPORT=5432 PGUSER=postgres PGDATABASE=postgres
export PGPASSWORD="$POSTGRES_PASSWORD" PGCONNECT_TIMEOUT=3
ready=false
for ((i=0; i<20; i++)); do
  if psql -X -w -Atq -v ON_ERROR_STOP=1 -c 'SELECT 1' >/dev/null 2>&1; then
    ready=true
    break
  fi
  sleep 2
done
if [[ "$ready" != true ]]; then
  echo '[FixOps] PostgreSQL admin connection unavailable. Verify existing volume credentials.' >&2
  exit 1
fi
# Do not expose SQL error text or password in client logs. The local postgres
# administrator can inspect sanitized diagnostics; no application DB grants are added.
if ! psql -X -w -q -v ON_ERROR_STOP=1 >/dev/null 2>&1 <<'SQL'
\getenv monitor_password MONITOR_PG_PASSWORD
BEGIN;
SELECT pg_advisory_xact_lock(hashtext('fixops_monitor_role_setup'));
SET LOCAL password_encryption = 'scram-sha-256';
SET LOCAL log_statement = 'none';
SET LOCAL log_min_error_statement = 'panic';
SELECT 'CREATE ROLE fixops_monitor NOLOGIN'
WHERE NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname='fixops_monitor')
\gexec
-- NOINHERIT alone does not prevent SET ROLE. Reject unexpected memberships.
DO $$
BEGIN
 IF EXISTS (SELECT 1 FROM pg_auth_members m JOIN pg_roles r
            ON r.oid=m.member OR r.oid=m.roleid WHERE r.rolname='fixops_monitor') THEN
   RAISE EXCEPTION 'Unexpected monitoring role membership; manual review required';
 END IF;
 IF EXISTS (SELECT 1 FROM pg_shdepend d JOIN pg_roles r ON r.oid=d.refobjid
            WHERE d.refclassid='pg_authid'::regclass AND r.rolname='fixops_monitor' AND d.deptype='o') THEN
   RAISE EXCEPTION 'Unexpected monitoring role ownership; manual review required';
 END IF;
END $$;
ALTER ROLE fixops_monitor LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS NOINHERIT PASSWORD :'monitor_password';
GRANT CONNECT ON DATABASE postgres TO fixops_monitor;
ALTER ROLE fixops_monitor SET default_transaction_read_only=on;
ALTER ROLE fixops_monitor SET statement_timeout='2s';
ALTER ROLE fixops_monitor SET idle_in_transaction_session_timeout='5s';
COMMIT;
SQL
then
  echo '[FixOps] Monitoring role provisioning failed. Review administrator permissions and existing role grants.' >&2
  exit 1
fi
unset POSTGRES_PASSWORD
export PGUSER=fixops_monitor PGPASSWORD="$MONITOR_PG_PASSWORD"
if [[ "$(psql -X -w -Atq -v ON_ERROR_STOP=1 -c 'SELECT 1' 2>/dev/null)" != 1 ]]; then
  echo '[FixOps] Monitoring role verification failed.' >&2
  exit 1
fi
echo '[FixOps] Dedicated PostgreSQL monitoring role verified.'
