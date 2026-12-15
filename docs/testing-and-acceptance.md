# MV Garage – Testovací plán pro školní odevzdání

## Automatizované testy

| Oblast | Co se ověřuje | Provedení |
|---|---|---|
| Unit Kotlin | Validace km napříč typy, výpočty a pravidla připomínek | `:app:testDebugUnitTest` |
| Unit Kotlin | Offline plán importu, ignorování cizího účtu a duplicit | `:app:testDebugUnitTest` |
| Unit Kotlin | Identifikace změněných metadat vozidel | `:app:testDebugUnitTest` |
| Room integrace | Uložení záznamů, FK a mazání vozidla s návaznými položkami | `:app:connectedDebugAndroidTest` |
| SQLite migrace | Spuštění ALTER 12→13 při zachování testovacího vozidla | `:app:connectedDebugAndroidTest` |
| Compose UI | Prázdné obrazovky a funkční akce pro reset filtrů | `:app:connectedDebugAndroidTest` |
| Backend | Validace, oprávnění vlastníka, 403/404/409, idempotentní update | `python -m pytest backend/tests -q` |

GitHub CI sestavuje debug APK, spouští Kotlin unit testy a kompiluje
Android instrumentační testy. Workflow `android-instrumentation.yml`
může spustit instrumentační testy na Android emulátoru v GitHub Actions.

## Ruční regresní matice

1. Aktualizovat nainstalovanou aplikaci bez smazání dat. Ověřit všechna vozidla,
   historii, dokumenty, fotografie a připomínky. Zkontrolovat migraci Room 12→13.
2. Bez internetu spustit aplikaci jako dříve přihlášený uživatel a ověřit lokální
   data. Vytvořit tankování, servis, výdaj, příjem a upravit údaje vozidla.
   Restartovat aplikaci stále offline.
3. Vrátit internet, zkontrolovat synchronizaci a opakovat ji několikrát.
   Nesmí přibýt duplicitní záznamy. Ověřit údaje na druhém zařízení po novém
   stažení (pouze synchronizované typy).
4. Na dvou zařízeních současně změnit údaje stejného vozidla. Druhé nahrání
   musí oznámit konflikt bez lokální ztráty.
5. Ověřit vytváření, úpravu i mazání všech lokálních typů záznamů včetně
   návaznosti km a položek servisu; ověřit, že serverové fuel/service záznamy
   nejde destruktivně editovat.
6. Fotoaparát CameraX: udělení/odmítnutí oprávnění, galerie, OCR, práce s
   účtenkou a kontrola po restartu; zkusit dočasně nedostupný soubor účtenky
   a opětovné stažení.
7. Dokumenty: PDF/JPG/PNG do 20 MB, překročení limitu, otevření z privátního
   úložiště, mazání a zachování ostatních dat.
8. Připomínky: datum, km, oba limity, interval opakování, dokončení, oprávnění
   oznámení, systémový WorkManager a offline chování.
9. Statistiky: porovnat náklady/příjmy s historií v období 3/12 měsíců,
   ověřit spotřebu plná–plná a prázdné stavy.
10. Ověřit malé displeje, české popisky, návraty a rotaci zařízení.
    Vyzkoušet tmavý režim a režim bez signálu.

## Známé limity

- Backendový `POST /vehicles/{id}/metadata` musí být nasazen dřív než bude
  synchronizace offline změn metadat úspěšná na produkci.
- Online konflikt nikdy nemá sám přepsat lokální změny. V detailu vozidla
  lze výslovně vybrat místní nebo serverovou verzi; pole se neslučují.
- Dokumenty, připomínky, příjmy a výdaje mají v této verzi lokální evidenci;
  fuel/service cloud je append-only.
- Emulátorové a fyzické testy se musí provést a zaznamenat; úspěšná
  kompilace je nenahrazuje.

## Android 17 / API 37 – kompatibilita Espresso

Na Pixel 7 emulátoru s Androidem 17 (API 37) se dříve Compose UI test
`EmptyStateComposeTest.emptyTimelineHasActionableRecovery` ukončil výjimkou
`NoSuchMethodException: android.hardware.input.InputManager.getInstance`.
Jde o starý Espresso reflection mechanismus, nikoliv prokázaný pád
samotné aplikace.

Instrumentační závislosti používají explicitně
`androidx.test.espresso:espresso-core:3.7.0` a kompatibilní
AndroidX Test runner/core/JUnit verze. GitHub Actions má testovat API 35 i
API 37. Test obsahuje skutečné kliknutí a ověření výsledné změny stavu;
nezjednodušovat jej pouhým `assertIsDisplayed`.

Příkazy pro ověření na lokálním emulátoru:

```powershell
cd C:\Users\Michal\Projects\MV-garage\android
.\gradlew.bat :app:dependencies --configuration debugAndroidTestRuntimeClasspath
.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest
.\gradlew.bat :app:connectedDebugAndroidTest
```

Zkontrolovat verzi Espresso 3.7.0 ve výpisu závislostí a všech pět
instrumentačních testů PASS. Varování Gradlu 9 o deprecated funkcích
nejsou příčinou této runtime výjimky a nezastavují sestavení.

### Android 17 SDK CI compatibility

Android 17 API 37 is published as SDK `platforms;android-37.0`, not `platforms;android-37`. The GitHub emulator workflow uses `api-level: '37.0'` and `channel: canary`. Previous CI failure `Failed to find package 'platforms;android-37'` occurred before app tests started, not in Compose UI.

## Regrese – české vstupy, připomínky a registrace

- České znaky se v textových polích neztrácejí, lze je zadat i přes Gboard.
- Lokální připomínka může být pouze km nebo pouze datum; opakovací intervaly jsou nezávislé. Prázdné upozornění bez obou spouštěčů je odmítnuté s jasnou hláškou.
- Výpadek Cloudflare Tunnel zobrazuje české vysvětlení, nevydává HTML jako chybu aplikace a nemaže lokální data.
- Skutečná registrace a ověřovací e-mail jsou BLOCKED, dokud veřejný endpoint /health nebude dostupný. Viz `docs/cloudflare-auth-outage.md`.
