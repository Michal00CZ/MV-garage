# MV Garage

Nativní Android aplikace pro správu osobních vozidel a jejich provozní historie. Školní semestrální projekt – Michal Vašíček. Aplikace funguje offline a volitelně synchronizuje podporovaná data s vlastním účtem.

## Funkce
- Garáž: vozidla, fotografie, údaje, tachometr, primární vozidlo.
- Tankování/nabíjení, účtenky přes CameraX nebo galerii, OCR, výpočet spotřeby.
- Servisní knížka: katalog a vlastní úkony, díly, položkové ceny.
- Příjmy a výdaje, historie, filtry, detaily a editace lokálních záznamů.
- Dokumenty PDF/obrázky, statistiky a grafy, servisní připomínky podle data/km přes WorkManager.
- Účet s e-mailovým ověřením, offline profil, synchronizace vozidel, metadat, energie, tankování, účtenek a servisu.

## Technologie a splnění zadání
| Požadavek | Realizace |
|---|---|
| Kotlin, Jetpack Compose bez XML layoutů | Nativní Android UI |
| ViewModel a oddělená datová vrstva | GarageViewModel, repository, Room DAO |
| Alespoň dvě obrazovky a navigace | Navigation Compose: přehled, garáž, záznamy, profil, formuláře, statistiky, dokumenty |
| Externí zdroj/služba zařízení | CameraX, ML Kit OCR, WorkManager, HTTPS REST API |
| Perzistence | Room/SQLite v13, nedestruktivní migrace |
| Pokročilé funkce | Kamera, OCR, notifikace, offline sync, konflikty |
| Sestavitelná aplikace | Debug APK, CI a lokální emulátor |
| Průběžný Git a README | Historie commitů a tato dokumentace |

## Spuštění
Android Studio: otevři složku `android/`, SDK 35, JDK 17, Gradle 8.13 (CI), zařízení API 26+. Výchozí API je `https://mvgarage-api.mvsoftware.cz`; přihlášení není podmínkou používání lokálních funkcí.

Windows PowerShell v kořeni repozitáře:
```powershell
cd android
# Pokud je lokálně dostupný Gradle wrapper:
.\gradlew.bat :app:testDebugUnitTest :app:installDebug
# Jinak použij Gradle 8.13 nebo Run v Android Studiu.
```
Neodinstalovávej existující aplikaci při aktualizaci. Podrobnosti: [Android](android/README.md).

## Architektura a dokumentace
- [Uživatelský návod](docs/user-guide.md)
- [Architektura](docs/architecture.md), [účty a synchronizace](docs/accounts-sync.md), [vozidla](docs/vehicle-sync.md)
- [Servis](docs/service.md), [provozní záznamy](docs/operations.md), [připomínky a přílohy](docs/reminders-attachments.md)
- [Backend](backend/README.md), [nasazení](deploy/README.md)
- [Testy a akceptace](docs/testing-and-acceptance.md), [předávací protokol](docs/release-acceptance.md)

## Rozsah
Android je funkční školní prototyp. Cloud dokumentů, připomínek, příjmů/výdajů a fotografií vozidel, změny/mazání serverového tankování a servisu, placené tarify, úplná delegace řidičů, iOS a MV Garage Office nejsou dokončené funkce této verze. Git neobsahuje skutečná uživatelská data ani produkční tajemství. Přístup učitele k repozitáři musí zajistit vlastník. Hodnocení určuje vyučující.
