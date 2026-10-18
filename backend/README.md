# MV Garage — vlastní API (vývojová verze)

Backend je nyní minimální Python FastAPI aplikace pro registraci e-mailem, ověření e-mailu, přihlášení, ověření relace a odhlášení. **Zatím není vhodná k veřejnému
nasazení:** chybí ochrana registračních požadavků podle IP, obnova hesla,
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

Registrace vrací stav 202. Pro získání relace je nutné ověřit odkaz\nz e-mailu voláním `POST /auth/verify-email` s JSON `{"token":"..."}`. Nikdy jej neloguj,
necommituj a neukládej nešifrovaně na mobilu. Hesla se v PostgreSQL ukládají
pouze jako Argon2 hashe; tokeny se ukládají jako SHA-256 digest a lze je
odvolat. Používej výhradně HTTPS mimo localhost.

## Co zbývá před napojením Androidu

1. E-mailové ověření, ochrana proti brute force a obnova hesla.
2. Řádná správa relací, audit, bezpečné nasazení a automatické API testy.
3. Auth klient v Androidu + zabezpečené ukládání tokenů.
4. Výslovný souhlas s přenosem lokálních dat a idempotentní import.
5. Ověřování vlastnictví, oprávnění a tarifních limitů u každého endpointu.

Už existují databázové migrace 001–008, ale toto API zatím nepřistupuje
k vozidlům, tankování ani uživatelskému úložišti.

## Ověření e-mailu a testy

Migrace 008 přidává jednorázové ověřovací odkazy (30 minut) a sdílený
počítadlový limit chybných přihlášení (5 pokusů / 15 minut na e-mailový
identifikátor). Po ověření e-mailu dostane klient relaci. Backend nyní
vyžaduje SMTP_HOST, SMTP_FROM a HTTPS PUBLIC_VERIFY_URL. Odkaz musí vést
na stránku/klienta, který odešle token do POST /auth/verify-email.
Provozní doručovací stránka zatím neexistuje.

```bash
cd ~/MV-garage/backend
python3 -m venv .venv
source .venv/bin/activate
pip install -r requirements-dev.txt
python -m pytest -q
cd ..
psql -v ON_ERROR_STOP=1 -d mvgarage -f database/tests/008_auth_hardening_smoke.sql
```

Tyto příkazy potřebují Python závislosti a běžící PostgreSQL s migracemi.
Testy zatím nepokrývají skutečnou SMTP doručitelnost, konkurentní pokusy,
import dat ani Android klienta. Produkční provoz vyžaduje HTTPS, ověřené
SMTP, per-IP edge throttling, reset hesla, audit, bezpečné nasazení a další
automatické integrační testy.
