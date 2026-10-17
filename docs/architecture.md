# MV Garage – architecture decision record 001

## Goal
Android school project: Kotlin + Jetpack Compose + ViewModel + Room, CameraX,
WorkManager; can run without server. iOS next semester; later self-hosted backend
(PostgreSQL plus HTTPS API) and MV Garage Office.

## Data ownership
- Git holds code, SQL migrations and documentation, **not production data**.
- Room is a local device database, **not** a second server shared by iOS.
- The PostgreSQL schema here is future server schema; Room schema will be separately
  implemented with matching stable UUIDs and domain semantics.
- Server authentication, token storage, API access control, tenant isolation, sync
  conflict resolution and payment verification are **not implemented yet**.

## Plan rules
- Free account: owner can interact ONLY with designated primary vehicle.
- Other vehicles are visible as minimal locked/inactive entries; no details or writes.
- On downgrade all invited drivers lose interaction access to **all** owner's
  vehicles, including the primary car. Invitations/permissions/data remain stored.
- Premium renewal restores eligibility; individual grants and invitation statuses
  still apply. Revoked drivers do not regain access.
- Owner sets primary vehicle while Premium; do not permit Free to cycle primary
  vehicles to evade the limit. The database enforces at most one primary, but
  assignment of one primary and plan transitions are backend responsibilities.
- Driver fuel writes belong to the vehicle-wide ledger, not a private copy.
  `FUEL_READ_OWN` vs `FUEL_READ_ALL` controls visibility. Later statistics must
  not disclose other drivers' data through aggregation.

## Critical security note
`vehicle_effective_state` is only a **business-rule helper**, not authorization.
Do NOT expose its rows or raw base tables to clients. Backend must check:
identity, account status, ownership, vehicle state, active subscription, active
membership and granular permission per action. Locked-card endpoint should
return minimal public-to-member vehicle metadata, never histories/documents.
Ensure row-level security or equivalent strictly enforced backend filtering.

## Future service notebook
- `service_records` is the mobile-facing unified service history.
- Manual record is authored by owner/authorized driver.
- Office-issued record references a completed `work_order` and must be immutable
  to owner except personal annotations; corrections use service-side audit.
- Integrate by trusted API / event processing, not by granting mobile app direct
  access to workshop order tables.

## Deliberate omissions in first two migrations
Actual fuel ledger, service history, invitations acceptance procedure, subscription
billing, locking of vehicle-level historical details, business API, sync engine,
RLS and Android app are not yet built. The SQL has been prepared but not run on a
PostgreSQL server in this deliverable.
