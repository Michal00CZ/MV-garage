# Vehicle operations – schema and ledger rules

## Ledgers
- `fuel_entries`: unified vehicle-wide fuel entries, attributed to creating account.
- `odometer_readings`: independent chronological history.
- `expenses`: expenses OTHER than fuel and service; never auto-duplicate fuel/maintenance charges.
- `expense_categories`: built-in categories and account-owned custom categories.

## Fuel visibility
- Owner can see all entries.
- Driver needs `FUEL_CREATE` to create.
- Driver with `FUEL_READ_OWN` reads only own entries.
- Driver with `FUEL_READ_ALL` reads the vehicle's entries regardless of author.
- No driver may perform ANY interaction while the owning account has Free, even with prior grants.
- Locked vehicle cards are minimal and show no private fuel/expense details.
- The DB schema alone does **not** enforce all driver permissions. The owner API is implemented; future full driver API must enforce these permissions, including guarding statistics and read endpoints.

## Units and math
- PETROL/DIESEL/LPG: liters; CNG: kg; ELECTRICITY: kWh. OTHER explicitly specifies a unit.
- Do not mix incomparable units in a single consumption series.
- Cost values use numeric decimal precision, with currency captured per operation.
- Monetary totals across currencies must not be added without a defined exchange rate.
- Consumption is computed from a full-to-full interval; include intervening partial fills.
- Odometer reading is a historical observation, not a single mutable number.
- `total_cost` is an explicitly saved transaction amount. Do not silently overwrite it
  with quantity × unit price when rounding or discounts differ.
- Postgres type checks prohibit negative values, but cross-entry odometer consistency,
  category ownership, and actor/vehicle authorization require further server-side rules.

## Applying locally
```bash
psql -v ON_ERROR_STOP=1 -d mv_garage_dev -f database/migrations/001_foundation.sql
psql -v ON_ERROR_STOP=1 -d mv_garage_dev -f database/migrations/002_vehicles.sql
psql -v ON_ERROR_STOP=1 -d mv_garage_dev -f database/migrations/003_operations.sql
psql -v ON_ERROR_STOP=1 -d mv_garage_dev -f database/tests/001_002_smoke.sql
psql -v ON_ERROR_STOP=1 -d mv_garage_dev -f database/tests/003_operations_smoke.sql
```

Use a disposable database for this historical smoke test. Later migrations 004–013 add service, attachments, auth and sync. See release-acceptance.md for verified current tests.
