# Nasazení MV Garage

DEV: /opt/mvserver/mv-garage-api, mv_garage_dev, mv_garage_api, http://10.10.10.10:8080/health.
PROD: /opt/mvserver/mv-garage-api-prod, mv_garage_prod, mv_garage_prod_api, https://mvgarage-api.mvsoftware.cz/health.
Obě DB běží v mv-postgres-dev, ale jsou oddělené. Git checkout: /opt/mvserver/mv-garage, main. Tajemství jen v serverových .env.

## Standard
Push na main spouští backend testy a kontrolu syntaxe, poté DEV release s autentizovaným E2E testem; PROD je explicitní GitHub Actions workflow Deploy MV Garage DEV and PROD s promote_prod=true po ověření DEV. Po jednorázové rekonciliaci je starší nezávislý deploy timer vypnut; Git sync timer zůstává zapnutý. Workflow předává očekávaný SHA root hookům, takže zastaralý běh odmítne jiný HEAD. Root-owned hooky se jednorázově instalují z reviewed main, runner nemá obecné sudo. Migrace 001–013 jsou známý rozsah a release hooky kontrolují přesný schválený historický strom; nové SQL vyžaduje samostatnou kontrolu, zálohu a aktualizaci hooků. Každá PROD promotion vytváří novou ověřenou zálohu. Image rollback nevrací SQL.

## Jednorázová rekonciliace po 16.12.2026
Oba kontejnery běží na efa7ef2. Android 0fda179. Migrační stromy jsou shodné. Po sjednocení main spusť na Debianu:
```bash
cd /opt/mvserver/mv-garage
git fetch origin main
git merge --ff-only origin/main
sudo bash deploy/reconcile-release.sh
```
Skript ověří server, čistý checkout, shodu backendu běžících image se zdroji, schéma, práva, zdraví a auth guard; zapíše skutečný stav a nainstaluje root-owned release hooky. Nevytváří nové image ani nerestartuje kontejnery; vypne starý nezávislý deploy timer, nikoli Git sync ani deploy service. Budoucí změny backendu nasazuje GitHub Actions po testech. Pokud jakákoliv kontrola selže, nepřepisuj ručně metadata nasazení.

## Ověření DEV
```bash
sudo env MV_GARAGE_E2E_IMAGE="$(sudo docker inspect -f '{{.Config.Image}}' mv-garage-api-dev)" python3 backend/scripts/dev_service_e2e.py
```
Pouze DEV, test používá unikátní dočasný účet, vozidlo a session, kontroluje metadata, katalog, položkové ceny, replay a uklízí vlastní data. Před PROD ověř výstup. SQL smoke 013 je rollback-only. Staré preview skripty jsou historické a pevně vázané na starší revize; nepoužívej je pro běžný release.

## Diagnostika
```bash
sudo mv-garage-release status
sudo docker ps --format 'table {{.Names}}\t{{.Image}}\t{{.Status}}'
sudo docker logs --tail 100 mv-garage-api-dev
sudo docker logs --tail 100 mv-garage-api-prod
```
Při 500 zkontroluj traceback a minimální práva; fuel_receipts potřebuje SELECT/INSERT/UPDATE kvůli SELECT FOR UPDATE. 422 je validační chyba, 409 konflikt metadat. Nevypisuj tajemství. Produkční zálohy jsou v /opt/mvserver/backups/mv-garage; test restore prováděj pouze na izolované DB.
