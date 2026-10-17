# MV Garage — Android

Nativní školní prototyp: Kotlin, Jetpack Compose, Material 3, Navigation Compose,
ViewModel, Repository a lokální databáze Room.

## Spuštění
Po instalaci Android Studio (JDK 17, Android SDK 35):

1. Naklonujte repozitář a v Android Studiu otevřete **podsložku `android/`**, nikoliv kořen monorepa.
2. V projektu zatím **není Gradle wrapper**. Pokud máte lokálně Gradle dostupný, v `android/` spusťte:
   ```bash
   gradle wrapper --gradle-version 8.13
   ./gradlew assembleDebug
   ```
   Ve Windows PowerShellu pro sestavení použijte `./gradlew.bat assembleDebug` (respektive `.\\gradlew.bat`).
3. Nebo vytvořte Gradle wrapper prostřednictvím Android Studia / lokální instalace Gradlu.
4. Po Gradle synchronizaci spusťte konfiguraci **app** na emulátoru (API 26+) nebo telefonu.

## Aktuálně implementováno
- První obrazovka: seznam vozidel a formulář pro vytvoření prvního vozidla.
- Druhá obrazovka: detail vozidla.
- Funkční navigace, ViewModel, Repository, Room Flow a lokální perzistence.
- Jeden primární vůz v offline Free prototypu.

## Rozpracováno / není hotovo
- Změny či odstranění vozidla, kompletní formulář s VIN/SPZ/fotografií.
- CameraX, WorkManager a ostatní povinné funkce pro plánovanou známku A.
- Přihlášení, Premium, oprávnění řidičů, REST API a synchronizace.
- Lokální omezení na jedno vozidlo není serverové bezpečnostní pravidlo.
- **Sestavení a běh zatím nejsou ověřené na Android emulátoru.**

## Architektura
UI → ViewModel → Repository → Room. iOS bude separátní klient; PostgreSQL migrace
ve `../database/` patří budoucímu self-hostovanému backendu, nikoliv přímo Room.
