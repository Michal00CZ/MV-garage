# MV Garage API

FastAPI + psycopg + PostgreSQL 15+ (server PostgreSQL 17). API poskytuje e-mailovou registraci/OTP, přihlášení a relace, vozidla a energii, tankování/účtenky, servisní katalog a záznamy. Produkce: https://mvgarage-api.mvsoftware.cz. Veřejný /health je liveness, chráněné endpointy vyžadují bearer.

## Lokální vývoj
Použij pouze novou testovací databázi, migračního uživatele a oddělenou API roli s minimálními oprávněními. Z kořene repozitáře:
```bash
for f in database/migrations/*.sql; do
  psql -v ON_ERROR_STOP=1 -d mvgarage_test -f "$f" || exit 1
done
cd backend
python3 -m venv .venv
source .venv/bin/activate
pip install -r requirements-dev.txt
export DATABASE_URL='postgresql://mvgarage_api:CHANGE_ME@127.0.0.1:5432/mvgarage_test'
python -m pytest -q
uvicorn app.main:app --host 127.0.0.1 --port 8000 --reload
```
SMTP a další konfigurace pouze přes lokální prostředí, viz [OTP](../docs/email-otp-rollout.md) a [deployment](../deploy/README.md). Nikdy necommituj tokeny, hesla ani dumpy.

## API
- /health; /auth/register, /auth/verify-code, legacy /auth/verify-email, /auth/resend-verification, /auth/login, /auth/me, /auth/logout.
- GET /vehicles, POST /vehicles/import, /vehicles/primary, /vehicles/{id}/metadata, GET/POST /vehicles/energy; GET /vehicles/{id}/drivers (owner listing only).
- GET/POST /fuel/sync, POST /fuel/receipt, GET /fuel/receipts a /fuel/receipt/{id}.
- GET/POST /service/catalog, GET/POST /service/sync.

OpenAPI je generováno FastAPI. Metadata používají expected_version, 409 při konfliktu; fuel/service jsou append-only s idempotentními UUID. Nezaměňovat funkční API s kompletní komerční bezpečnostní certifikací; platby, reset hesla, plná správa řidičů a další cloudové typy zůstávají mimo rozsah.
