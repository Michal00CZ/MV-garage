#!/usr/bin/env bash
# Deliberate one-time deletion of precisely identified MV Garage test identities.
set -Eeuo pipefail
[[ $(id -u) -eq 0 ]] || { echo "Run with sudo" >&2; exit 1; }
CONTAINER=mv-postgres-dev
DIR=/opt/mvserver/backups/mv-garage/test-account-cleanup-$(date -u +%Y%m%dT%H%M%SZ)
install -d -m 700 -o root -g root "$DIR"
declare -A ACCOUNTS=(
  [mv_garage_dev]=c0df12b0-f569-40dd-b6c6-7de59d9b39b9
  [mv_garage_prod]=65a12529-85ad-45fa-a35c-ed34dd7b4cda
)
PSQL=(docker exec -i "$CONTAINER" psql -X -U mvpostgres -v ON_ERROR_STOP=1)
echo "Targeted account cleanup, backup directory: $DIR"
echo "WARNING: Both test accounts will be permanently removed, including their sessions."
echo "Existing catalog/seed records are retained. Unknown/nonempty domain tables abort."
read -r -p "Type DELETE-TWO-TEST-ACCOUNTS to proceed: " reply
[[ "$reply" == DELETE-TWO-TEST-ACCOUNTS ]] || { echo "Cancelled"; exit 1; }

# Validate exact account identities and domain rows before any deletion.
check_database() {
 local db="$1" id="$2"
 "${PSQL[@]}" -d "$db" <<SQL
BEGIN TRANSACTION READ ONLY;
DO \$\$
DECLARE r record; n bigint; allowed text[] := ARRAY[
'accounts','account_auth_identities','account_password_credentials',
'account_sessions','auth_email_challenges','auth_login_throttle',
'auth_request_rate_limits','expense_categories','permission_catalog',
'subscription_plans'];
BEGIN
 IF (SELECT count(*) FROM public.accounts) <> 1 OR
    NOT EXISTS (SELECT 1 FROM public.accounts WHERE id='$id'::uuid AND deleted_at IS NULL)
 THEN RAISE EXCEPTION 'Unexpected accounts in $db'; END IF;
 IF (SELECT count(*) FROM public.account_auth_identities WHERE account_id='$id'::uuid) <> 1
    OR (SELECT count(*) FROM public.account_password_credentials WHERE account_id='$id'::uuid) <> 1
 THEN RAISE EXCEPTION 'Unexpected identity/credential count in $db'; END IF;
 FOR r IN SELECT tablename FROM pg_tables WHERE schemaname='public'
 LOOP
   IF r.tablename <> ALL(allowed) THEN
     EXECUTE format('SELECT count(*) FROM public.%I',r.tablename) INTO n;
     IF n <> 0 THEN RAISE EXCEPTION 'Unexpected % rows in %.%', n,'public',r.tablename; END IF;
   END IF;
 END LOOP;
 IF EXISTS (SELECT 1 FROM public.expense_categories WHERE owner_account_id IS NOT NULL)
 THEN RAISE EXCEPTION 'Owned expense categories exist'; END IF;
 IF (SELECT count(*) FROM public.account_sessions WHERE account_id='$id'::uuid) <> 1
    OR (SELECT count(*) FROM public.auth_email_challenges WHERE account_id='$id'::uuid) <> 1
 THEN RAISE EXCEPTION 'Unexpected auth session/challenge count'; END IF;
END \$\$;
ROLLBACK;
SQL
}
for db in mv_garage_dev mv_garage_prod; do
 echo "Preflight: $db"
 check_database "$db" "${ACCOUNTS[$db]}"
done
for db in mv_garage_dev mv_garage_prod; do
 echo "Backing up $db"
 docker exec "$CONTAINER" pg_dump -U mvpostgres -d "$db" -Fc --no-owner --no-acl > "$DIR/$db.dump"
 test -s "$DIR/$db.dump"
 docker exec -i "$CONTAINER" pg_restore --list < "$DIR/$db.dump" >/dev/null
 chmod 600 "$DIR/$db.dump"
done
sha256sum "$DIR"/*.dump > "$DIR/SHA256SUMS"
chmod 600 "$DIR/SHA256SUMS"
echo "Both backups created and pg_restore catalogs validated."
for db in mv_garage_dev mv_garage_prod; do
 id="${ACCOUNTS[$db]}"
 echo "Deleting target identity in $db"
 # The same account and domain-state safeguards are rechecked INSIDE the
 # transaction to prevent deletion if changes occurred after backup.
 "${PSQL[@]}" -d "$db" <<SQL
BEGIN;
DO \$\$
DECLARE r record; n bigint; allowed text[] := ARRAY[
'accounts','account_auth_identities','account_password_credentials',
'account_sessions','auth_email_challenges','auth_login_throttle',
'auth_request_rate_limits','expense_categories','permission_catalog',
'subscription_plans'];
BEGIN
 IF (SELECT count(*) FROM public.accounts) <> 1 OR
    NOT EXISTS(SELECT 1 FROM public.accounts WHERE id='$id'::uuid AND deleted_at IS NULL)
 THEN RAISE EXCEPTION 'Accounts changed since preflight'; END IF;
 IF (SELECT count(*) FROM public.account_auth_identities WHERE account_id='$id'::uuid) <> 1
    OR (SELECT count(*) FROM public.account_password_credentials WHERE account_id='$id'::uuid) <> 1
    OR (SELECT count(*) FROM public.account_sessions WHERE account_id='$id'::uuid) <> 1
    OR (SELECT count(*) FROM public.auth_email_challenges WHERE account_id='$id'::uuid) <> 1
 THEN RAISE EXCEPTION 'Auth records changed since backup'; END IF;
 FOR r IN SELECT tablename FROM pg_tables WHERE schemaname='public' LOOP
   IF r.tablename <> ALL(allowed) THEN
     EXECUTE format('SELECT count(*) FROM public.%I',r.tablename) INTO n;
     IF n <> 0 THEN RAISE EXCEPTION 'Domain table % has % rows; abort',r.tablename,n; END IF;
   END IF;
 END LOOP;
 IF EXISTS(SELECT 1 FROM public.expense_categories WHERE owner_account_id IS NOT NULL)
 THEN RAISE EXCEPTION 'Account-owned categories exist'; END IF;
END \$\$;
DELETE FROM public.auth_email_challenges WHERE account_id='$id'::uuid;
DELETE FROM public.account_sessions WHERE account_id='$id'::uuid;
DELETE FROM public.account_auth_identities WHERE account_id='$id'::uuid;
DELETE FROM public.account_password_credentials WHERE account_id='$id'::uuid;
DELETE FROM public.accounts WHERE id='$id'::uuid;
DO \$\$ BEGIN
 IF EXISTS(SELECT 1 FROM public.accounts WHERE id='$id'::uuid)
 THEN RAISE EXCEPTION 'Deletion verification failed'; END IF;
END \$\$;
COMMIT;
SELECT count(*) AS accounts_remaining FROM public.accounts;
SQL
done
echo "Cleanup completed. Backups retained at $DIR"
