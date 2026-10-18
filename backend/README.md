# MV Garage — vlastní API (vývojová verze)

Backend je nyní minimální Python FastAPI aplikace pro registraci e-mailem,
přihlášení, ověření relace a odhlášení. **Zatím není vhodná k veřejnému
nasazení:** chybí ověření e-mailu, omezení četnosti přihlášení, obnova hesla,
bezpečná produkční konfigurace, monitoring a synchronizační endpointy.
Google/Apple login a placené tarify nejsou zapojeny. Android stále pracuje
pouze offline; nijak neposílá data na server.

## Lokální vývoj (macOS; PostgreSQL 15+ musí být dostupné)

Z kořene repo, v nově vytvořené **prázdné testovací databázi** aplikuj
migrace ve vzestupném pořadí (použij oprávněného migračního DB uživatele):

```bash
for f in database/migrations/00*.sql; do
  psql -v ON_ERROR_STOP=1 -d mvgarage -f "$f" || break
done
```

Backend spouštěj samostatným DB uživatelem pouze s nezbytnými právy.
Ve složce backend vytvoř virtuální prostředí:

```bash
cd backend
python3 -m venv .venv
source .venv/bin/activate
pip install -r requirements.txt
export DATABASE_URL='postgresql://mvgarage_api:CHANGE_ME@127.0.0.1:5432/mvgarage'
uvicorn app.main:app --host 127.0.0.1 --port 8000 --reload
```

Příklad lokálního ověření (žádná skutečná osobní data):

```bash
curl -s http://127.0.0.1:8000/health
curl -s -X POST http://127.0.0.1:8000/auth/register \
  -H 'Content-Type: application/json' \
  -d '{"email":"test@example.invalid","password":"ReplaceWithStrongTestPassword123!"}'
```

Odpověď z registrace obsahuje dočasný bearer token. Nikdy jej neloguj,
necommituj a neukládej nešifrovaně na mobilu. Hesla se v PostgreSQL ukládají
pouze jako Argon2 hashe; tokeny se ukládají jako SHA-256 digest a lze je
odvolat. Používej výhradně HTTPS mimo localhost.

## Co zbývá před napojením Androidu

1. E-mailové ověření, ochrana proti brute force a obnova hesla.
2. Řádná správa relací, audit, bezpečné nasazení a automatické API testy.
3. Auth klient v Androidu + zabezpečené ukládání tokenů.
4. Výslovný souhlas s přenosem lokálních dat a idempotentní import.
5. Ověřování vlastnictví, oprávnění a tarifních limitů u každého endpointu.

Už existují databázové migrace 001–007, ale toto API zatím nepřistupuje
k vozidlům, tankování ani uživatelskému úložišti.
