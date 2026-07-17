-- Dedicated database for Keycloak (separate from the `keel` control-plane DB).
-- Runs only on first Postgres init (empty pgdata volume). For an existing volume, create it once:
--   docker compose -f ops/docker-compose.yml exec postgres psql -U keel -c 'CREATE DATABASE keycloak;'
CREATE DATABASE keycloak;
CREATE DATABASE keel_admin_db;
