# MV Garage — režimy uživatele, registrace a synchronizace (návrh v1)

## Princip
Android Room zůstává zdrojem dat pro offline UI. Nepřihlášený host
má jen lokální data a volitelný vlastní export/obnovu (Google Drive).
iOS implementuje podobný vlastní lokální store + iCloud export/obnovu.
Tyto osobní zálohy **nejsou** MV Garage sync server.

Přihlášený účet používá stejné offline UI a synchronizační outbox.
Přihlášení, serverové ukládání a cloudové zálohy zatím **nejsou
implementované**. Žádný přenos dat z telefonu v aktuálním APK neprobíhá.

## Plány
| Plán | Počet aktivních aut | Počet různých řidičů |
| --- | ---: | ---: |
| Guest Free | 1 lokální | 1 (bez sdílení) |
| Account Free | 1 primární | 1 (bez sdílení) |
| Premium | 10 | 5 **včetně vlastníka** |
| Fleet | podle aktivně uhrazeného limitu | neomezeně |

Driver quota counts distinct accounts shared across all owned vehicles;
the owner is counted once and has at most four distinct invitees in Premium.
No extra quota per car. Fleet billing is based on ACTIVE vehicles, not archives.

### Vynucování oprávnění
Backend authenticates each request and resolves an account by provider subject
(server-side). Never trust client claims of account ID, plan, vehicle owner or
device ID. Account row lock + quota check in same transaction for invitations
and new vehicles; view alone does NOT enforce the limit. Check plan grants,
paid Fleet vehicle limit, vehicle state, invited-member permission and status
on every read and write. In Free, only designated primary vehicle works for
owner; invited drivers' access always pauses. Locked cars keep data but expose
only a minimal non-interactive owner card. No client-facing database connection.

## Local -> registered-account onboarding
1. New account or existing-account login via future trusted identity provider.
2. Existing anonymous Room database is kept untouched; ask explicit consent to
   upload and merge (especially if the target account already has data).
3. Create authenticated device record (device UUID is NOT an auth token).
4. Generate stable import batch UUID; each local entity keeps its local UUID.
5. Validate ownership, required fields, referential integrity and quotas.
   Map each local ID to one server ID in local_import_id_map.
6. Server transaction writes batch and maps atomically. Retry same ID is
   idempotent; conflicting mappings are an error, not an implicit overwrite.
7. Client only acknowledges imported local records after server success.
8. After import, normal sync applies version-aware mutations using
   sync_mutations(account, device, mutation_id) as deduplication keys.
9. On mismatch return a conflict with safe server state; do not silently
   discard offline edits or merge another owner's records.
10. Log out stops server sync; explicitly offer keep-local vs remove-local
    policy with warning. Never delete data silently.

### Security
- Never store user passwords or refresh tokens as plaintext in PostgreSQL.
- Device credential storage: Android Keystore / iOS Keychain.
- Use TLS and authenticated backend, rotating/revocable sessions.
- Avoid uploading user data before login/explicit consent.
- External personal backups: encrypted, integrity-checked, versioned bundles,
  user-initiated restore with preview and duplicate handling.
- Authentication, sync handlers, role checks, encryption and backup clients
  require separate implementation and integration tests.

## Implementation milestones
- [x] Database 006: auth identity mapping, Fleet grants, device registry,
      import batch ID mapping, mutation replay protection.
- [ ] Dedicated authentication service and endpoints; session handling.
- [ ] Android account page (guest/registered UI) and sign-in provider SDK.
- [ ] Transactional server API with quota enforcement and tests.
- [ ] Android Room sync metadata/outbox + non-destructive data migration.
- [ ] Local onboarding/import preview, idempotent server import and conflicts.
- [ ] Cloud backup/restore via Google Drive and later iCloud.
- [ ] Premium / Fleet billing validation, invitation flow, permissions.

The 006 migration only provides persistence primitives. It is not production
authorization, a completed sync protocol, or a working registration feature.

### Service sync diagnostics

The Android sync log tag `MVGarageSync` reports counts of local, eligible,
unlinked, owner-mismatched and locked service records without recording their
contents or account identifiers. The app preserves unlinked records and reports
them as pending; it does not bypass account or vehicle access restrictions.
Service catalog, upload and download are attempted independently, and an upload
is checked against the returned service IDs before reporting success.
Network retries trigger on a validated connection transition rather than every
capability notification. The receipt upload role requires UPDATE as well as
SELECT and INSERT because the API uses SELECT FOR UPDATE.

For a real-device regression test, install the debug APK over the existing
application without clearing storage (same package/signature), create a service
record, verify POST /service/sync and its ID in the server GET result, and inspect
`adb logcat -d -s MVGarageSync:I` if records remain pending. Repeat after a network
disconnect/reconnect; check that locked and other-account vehicles stay excluded.
