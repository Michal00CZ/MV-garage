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


## MV Software branding (0.3)
The Android launch experience now uses the system splash (dark background and MV Garage
vector icon) followed by a 3.2-second Compose MV Software brand introduction:
black #080808, red #E83A32, logo fade/scale, red sweep line, tagline, fade out.
The **original MV Software bitmap logo and the approved rendered MV Garage logo PNG
are not yet committed**; the current vector app icon and intro lettering are
programmatic approximations, not pixel-identical reproductions. Replace the brand
artwork with approved source assets before final release.

After `git pull`, build on macOS:
```bash
cd ~/MV-garage/android
./gradlew clean assembleDebug
```
Then rerun the app in Android Studio to see the branded launch. The first system
splash is a short OS-managed phase; the app intro is a separate Compose animation.

## Brand asset provenance
Original `mvsoftware_logo.png` is copied byte-for-byte from `Michal00CZ/mv_fitness_app/assets/branding/mvsoftware-logo.png` (Git blob SHA `e08130c20fcd4531076ccaa95e940b9665181443`). `BrandIntro.kt` ports the Flutter 3200 ms sequence from `lib/core/presentation/mvsoftware_intro.dart`. This replaces the temporary MV typographic placeholder. The separate Android OS splash still uses the simplified MV Garage adaptive-icon vector.
