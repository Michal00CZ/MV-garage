# MV Garage – Android prototyp

Nativní aplikace v Kotlinu: Jetpack Compose, Navigation Compose, ViewModel,
Repository, Room (schéma v13), CameraX, Google ML Kit OCR a REST API (FastAPI).
Aplikaci lze používat i bez přihlášení a bez internetu.

## Spuštění a sestavení

Otevři v Android Studiu složku `android/`. Požadováno Android SDK 35,
JDK 17+ a Gradle 8.13 (CI používá JDK 17). Pokud lokální instalace obsahuje
`gradlew.bat`, spusť:

```powershell
cd android
.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug
```

Pokud wrapper v repozitáři není, lze použít nainstalovaný Gradle 8.13:
`gradle :app:testDebugUnitTest :app:assembleDebug`.
V Android Studiu zvol konfiguraci **app** a spusť na zařízení API 26+.

## Aktuální funkce

- Vozidla, detail a úpravy údajů, fotografie z CameraX/galerie, odstranění
  **lokálního** vozidla s potvrzením; Room FK CASCADE maže i jeho záznamy.
- Tankování/nabíjení: fotografie účtenky přes **vlastní CameraX preview**,
  galerie, OCR (ML Kit), uložená příloha a historie.
- Servis: katalog/vlastní úkony, díly, položkové ceny, více úkonů.
- Příjmy a výdaje: kategorie, položky, historie a filtrování.
- Rozklikávací detaily, úpravy a mazání **lokálních** záznamů.
- Tachometr validovaný napříč typy, podle data a času, v databázových
  transakcích. Editace ignoruje právě upravovaný záznam.
- Offline ukládání a obnovení dat po restartu, částečná autentizace a synchronizace.

## Důležité omezení serverové synchronizace

Backend přijímá tankování a servis jako append-only záznamy.
Proto **úpravy a mazání tankování/servisu u vozidel se serverId jsou zablokovány**
a aplikace to vysvětlí. Jinak by se lokálně smazaný záznam mohl při další
synchronizaci stáhnout znovu. Příjmy a výdaje jsou momentálně lokální.
**Mazání serverově synchronizovaného vozidla** není povoleno, dokud nebude
existovat autorizovaná serverová operace a synchronizace odstranění.
Fotografie vozidla se ukládají jen lokálně a mezi zařízeními se nesynchronizují.

## Přístup k fotoaparátu

V manifestu je oprávnění CAMERA (s volitelným hardwarem). Aplikace požádá
o povolení při otevření CameraX náhledu; když není dostupná kamera, lze vybrat
obrázek z galerie. Fotografie jsou v privátním adresáři aplikace:
`files/vehicle_photos` a `files/fuel_receipts`.

## Další úkoly před školním odevzdáním

WorkManager upozornění, grafy a statistiky, dokumenty vozidla, rozsáhlejší
automatické testy Room/migrací/UI a finální kontrola konzistence dokumentace.
Produkční backend a iOS patří do samostatné rozvojové etapy.

## Nové funkce aktualizace 5–7

- **Dokumenty vozidla**: Garáž → vozidlo → Dokumenty. PDF a obrázky do
  20 MB se kopírují do privátního úložiště v telefonu. Lze přidat fotografii
  přes CameraX, otevřít dokument a bezpečně jej smazat. Soubory jsou jen
  lokální, zatím nemají cloudovou synchronizaci.
- **Statistiky**: Garáž → vozidlo → Statistiky a náklady; filtry
  3/12 měsíců/celá historie, grafy měsíčních nákladů a příjmů,
  rozdělení nákladů a spotřeba z validních cyklů plná–plná.
- **Připomínky**: Garáž → vozidlo → Servisní připomínky, termín podle
  data a/nebo tachometru, předstih, opakování a označení splnění.
  WorkManager provádí kontroly offline při změně nájezdu a přibližně
  jednou denně. Přesná hodina oznámení není garantována; na Android 13+
  musí být notifikace povolené.
- **Editace tankování**: stejný posuvný formulář jako při přidání.
- **Offline účet**: poslední ověřený profil je uložen šifrovaně se
  zachovanou relací. Pokud není síť, zobrazí se příslušná lokální data,
  po opětovném připojení proběhne pokus o synchronizaci.
  Server umí synchronizovat vozidla, tankování a servis; nepodporované
  úpravy serverových záznamů, dokumenty a připomínky zůstávají lokální.
- **Room migrace 11→12** zachová dosavadní záznamy a přidá tabulky
  vehicle_documents, service_reminders. Pro aktualizaci nemaž data aplikace.

### Manuální regresní kontrola

Ověř zachování stávajících dat, posuvný formulář úpravy tankování,
PDF a foto dokumentů po restartu, grafy vůči historii, vytváření
a dokončování připomínek i zobrazení přihlášených vozidel offline.

## Stabilizace pro odevzdání – offline režim, UX a testy

- Room 12→13 přidává `detailsDirty` a `remoteVersion`. Změny údajů
  již synchronizovaného vozidla se ukládají do telefonu a nepřepisují se při
  stahování serverového seznamu. Nahrávají se přes autorizovaný verzovaný
  endpoint `POST /vehicles/{id}/metadata`; chybná nebo konfliktní verze končí HTTP 409,
  **místní změny se neztrácejí**. Při souběžné úpravě na jiném zařízení aplikace uchová místní verzi a
  nabídne na detailu vozidla výslovnou volbu „Ponechat místní“ /
  „Přijmout server“. Nejde o sloučení jednotlivých polí.
  Nový endpoint musí být nejprve nasazen na backend.
- Jediný mutex serializuje synchronizaci při startu, návratu sítě, návratu
  z pozadí a po nových záznamech. Chyba jedné oblasti nezabrání přenosu
  ostatních. UUID záznamů pomáhají předcházet duplicitám.
- Ztracenou lokální účtenku aplikace znovu stáhne, pokud je na serveru.
- Přehled ukazuje offline/sync stav a nabídne opakování při chybě; karty vozidel
  označují neodeslané změny. Prázdné obrazovky a editace mají srozumitelnou
  navigaci a návrat.
- `testDebugUnitTest`: pravidla importu, porovnání metadat, validační logika
  tachometru, statistiky a připomínky.
- `assembleDebugAndroidTest`: kompilace instrumentačních testů.
  `connectedDebugAndroidTest` na emulátoru: Compose UI, Room FK/cascade,
  zachování metadat v migračním skriptu 12→13.
- Backend: `python -m pytest backend/tests -q`; Pydantic validace,
  idempotence opakování, autorizační a kolizní scénáře endpointu.
- Školní aplikace je stále prototyp. Cloud dokumentů a připomínek a update/delete
  serverového tankování/servisu nejsou v rozsahu této aktualizace.

### Reprodukovatelné příkazy (PowerShell)

```powershell
cd C:\Users\Michal\Projects\MV-garage\android
.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest
# Když je připojen emulator (Android Studio):
.\gradlew.bat :app:connectedDebugAndroidTest
```

Po změně větve používej `git fetch origin`, `git switch ...` a
`git pull --ff-only`. Při přechodu na novou verzi **neodinstalovávej**
aplikaci ani neprováděj Clear data: ověřujeme migraci skutečné lokální DB.
