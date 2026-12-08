#!/usr/bin/env sh
set -eu
PG_AGENT_PASSWORD=$(cat /run/secrets/postgres-agent-password)
export PG_AGENT_PASSWORD
psql --username "$POSTGRES_USER" --dbname postgres --set ON_ERROR_STOP=1 <<'SQL'
\getenv agent_password PG_AGENT_PASSWORD
CREATE ROLE education_agent LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE PASSWORD :'agent_password';
CREATE DATABASE education_agent OWNER education_agent;
REVOKE ALL ON DATABASE education_agent FROM PUBLIC;
GRANT CONNECT ON DATABASE education_agent TO education_agent;
SQL
unset PG_AGENT_PASSWORD
