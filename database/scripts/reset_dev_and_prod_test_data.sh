#!/usr/bin/env bash
# Explicit, destructive TEST RESET for both MV Garage databases.
# Keeps schema, global catalogs, migrations and backups; removes ALL user/domain data.
set -Eeuo pipefail
[[ "$(id -u)" == 0 ]] || { echo "Run as root with sudo" >&2; exit 1; }
CONTAINER=mv-postgres-dev
DBS=(mv_garage_dev mv_garage_prod)
BACKUP_DIR="/opt/mvserver/backups/mv-garage/full-test-reset-$(date -u +%Y%m%dT%H%M%SZ)"
LOCK=/run/lock/mv-garage-full-test-reset.lock
exec 9>"$LOCK"
flock -n 9 || { echo "Another reset is running"; exit 1; }
command -v docker >/dev/null
docker inspect "$CONTAINER" >/dev/null
echo "DANGER: this permanently deletes ALL users, vehicles, fuel, services, sessions,"
echo "         imports, invitations and other user data in DEV AND PROD."
echo "It keeps global catalog entries and the database schemas."
echo "Type RESET-DEV-AND-PROD-ALL-DATA to continue:"
read -r CONFIRM
[[ "$CONFIRM" == "RESET-DEV-AND-PROD-ALL-DATA" ]] || { echo "Cancelled"; exit 1; }
install -d -o root -g root -m 700 "$BACKUP_DIR"
PSQL=(docker exec -i "$CONTAINER" psql -X -U mvpostgres -v ON_ERROR_STOP=1)
# Data-only preflight, including sanity checks that catalogs and source tables exist.
for DB in "${DBS[@]}"; do
  echo "Preflight $DB"
  "${PSQL[@]}" -d "$DB" <<'SQL'
DO $$
DECLARE missing text;
BEGIN
 IF to_regclass('public.accounts') IS NULL OR
    to_regclass('public.vehicles') IS NULL OR
    to_regclass('public.vehicle_local_origins') IS NULL OR
    to_regclass('public.permission_catalog') IS NULL OR
    to_regclass('public.subscription_plans') IS NULL OR
    to_regclass('public.expense_categories') IS NULL
 THEN RAISE EXCEPTION 'Expected MV Garage schema is incomplete'; END IF;
END $$;
SELECT 'accounts' AS entity, count(*) AS rows FROM public.accounts
UNION ALL SELECT 'vehicles', count(*) FROM public.vehicles
UNION ALL SELECT 'vehicle_local_origins', count(*) FROM public.vehicle_local_origins;
SQL
done
# COMPLETE BOTH BACKUPS BEFORE MODIFYING EITHER DATABASE.
for DB in "${DBS[@]}"; do
  FILE="$BACKUP_DIR/$DB.dump"
  echo "Backing up $DB => $FILE"
  docker exec "$CONTAINER" pg_dump -U mvpostgres -d "$DB" -Fc > "$FILE"
  test -s "$FILE"
  docker exec -i "$CONTAINER" pg_restore --list < "$FILE" >/dev/null
  chmod 600 "$FILE"
done
(cd "$BACKUP_DIR" && sha256sum ./*.dump > SHA256SUMS)
chmod 600 "$BACKUP_DIR/SHA256SUMS"
echo "Both backups validated: $BACKUP_DIR"
# Include every real user table, including future tables, except immutable global catalogs.
# TRUNCATE without CASCADE refuses any unforeseen external foreign key dependencies.
# This is intentionally fail-closed to avoid silently clearing reference catalogs.
for DB in "${DBS[@]}"; do
  echo "Resetting $DB in one transaction"
  "${PSQL[@]}" -d "$DB" <<'SQL'
BEGIN;
DO $$
DECLARE
  targets text;
  saved_catalog_count bigint;
BEGIN
  CREATE TEMP TABLE preserved_expense_categories ON COMMIT DROP AS
    SELECT * FROM public.expense_categories WHERE owner_account_id IS NULL;
  SELECT count(*) INTO saved_catalog_count FROM preserved_expense_categories;
  SELECT string_agg(format('%I.%I', schemaname, tablename), ', ' ORDER BY tablename)
    INTO targets
  FROM pg_tables
  WHERE schemaname = 'public'
    AND tablename NOT IN ('permission_catalog', 'subscription_plans')
    AND tablename NOT LIKE 'schema_migrations%';
  IF targets IS NULL THEN RAISE EXCEPTION 'No target tables found'; END IF;
  EXECUTE 'TRUNCATE TABLE ' || targets || ' RESTART IDENTITY';
  INSERT INTO public.expense_categories SELECT * FROM preserved_expense_categories;
  IF (SELECT count(*) FROM public.expense_categories) <> saved_catalog_count
    OR EXISTS(SELECT 1 FROM public.expense_categories WHERE owner_account_id IS NOT NULL)
  THEN RAISE EXCEPTION 'Shared expense categories restore failed'; END IF;
  IF (SELECT count(*) FROM public.accounts) <> 0
    OR (SELECT count(*) FROM public.vehicles) <> 0
    OR (SELECT count(*) FROM public.vehicle_local_origins) <> 0
  THEN RAISE EXCEPTION 'Reset verification failed; transaction rolled back'; END IF;
END $$;
COMMIT;
SELECT 'accounts' AS entity, count(*) AS rows FROM public.accounts
UNION ALL SELECT 'vehicles', count(*) FROM public.vehicles
UNION ALL SELECT 'vehicle_local_origins', count(*) FROM public.vehicle_local_origins;
SQL
done
echo "SUCCESS: DEV and PROD test data reset. Verified backups: $BACKUP_DIR"
