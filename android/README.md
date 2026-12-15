# MV Garage – Android prototyp

Nativní aplikace v Kotlinu: Jetpack Compose, Navigation Compose, ViewModel,
Repository, Room (schéma v11), CameraX, Google ML Kit OCR a REST API (FastAPI).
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
