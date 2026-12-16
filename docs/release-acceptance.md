# Předávací protokol – 16.12.2026

## Školní minimum a rozšíření
Kotlin, Compose bez XML layoutů, ViewModel/repository, navigace více obrazovek, využití služby zařízení, Room, CameraX, WorkManager, statistiky, dokumentace a historie Git jsou implementovány. Sestavení a spuštění na Pixel 7 AVD Android 17 bylo doloženo. Přístup učitele do repozitáře musí ověřit vlastník; konečné hodnocení není možné garantovat.

## Doložené výsledky
| Test | Výsledek |
|---|---|
| Android APK + unit testy, revize 0fda179 | [PASS](https://github.com/Michal00CZ/MV-garage/actions/runs/49794314481) |
| Android emulátor integrační testy | [PASS](https://github.com/Michal00CZ/MV-garage/actions/runs/49794314364) |
| Backend testy | [PASS](https://github.com/Michal00CZ/MV-garage/actions/runs/49794314294) |
| Backend checks | [PASS](https://github.com/Michal00CZ/MV-garage/actions/runs/49794314333) |
| DEV live E2E efa7ef2 | PASS: metadata, katalog, servis s položkami/cenami, replay, cleanup |
| PROD image efa7ef2 | PASS: health 200, chráněné endpointy 401, samostatná záloha |
| PROD service ledger | 1 záznam, 1 úkon, 0 dílů – potvrzeno SQL |
| Android 0fda179 lokální instalace a force-stop/start | BUILD SUCCESSFUL, obrazovka Data synchronizována |

Předchozí chyby: chybějící UPDATE grant fuel_receipts; zastaralé API bez metadat/verze; NULL engine při UPDATE; literal "null" při dekódování VIN; opakované síťové callbacky. Opraveno v historii commitů.

## Zbývající ověření
Finální sjednocená revize a release hooky musí projít CI a provozní rekonciliací. Ruční matice v testing-and-acceptance.md je plán, nikoli automaticky splněný protokol: fyzický telefon, kompletní offline/reconnect scénáře, dvě zařízení, skutečná SMTP doručitelnost a kompletní UX. Neprohlašujeme 100 % všech budoucích komerčních funkcí ani garantované hodnocení A.

## Při předání vyučujícímu
- Předat URL repozitáře a zajistit oprávnění k jeho čtení; neposkytovat serverová přihlašovací data.
- Při demonstraci: start bez sítě, vozidlo, tankování a CameraX/OCR, servis s položkami, statistika, dokument a připomínka. Ukázat obnovu dat po restartu.
- Hodnoticí úroveň A je cíl návrhu (reálný prototyp s kombinací funkcí); samotné splnění povinného minima a rozšíření nelze zaměnit za rozhodnutí vyučujícího.
