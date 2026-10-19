# Android autentizace – konfigurace API

Produkční backend již běží na **https://mvgarage-api.mvsoftware.cz** přes
Cloudflare Tunnel. Android Kotlin/Jetpack Compose projekt je v `android/`;
původní checkpoint z jiného chatu zmiňuje Flutter, ale aktuální GitHub
obsahuje implementaci Kotlin, nikoli Flutter projekt.

Aplikace používá veřejné produkční HTTPS API jako **výchozí adresu**.
Běžný uživatel ani vývojář ji ručně nenastavuje.

Pro izolované DEV testování lze adresu přepsat parametrem sestavení:

```bash
./gradlew :app:assembleDebug -PmvGarageApiUrl=http://10.10.10.10:8080
```

Adresa 10.10.10.10 je dostupná pouze na LAN; přes internet funguje
produkční HTTPS hostname. Testovací HTTP výjimka je dostupná pouze v debug
sestavení; produkční/release klient odmítne HTTP. Neukládej do Git repozitáře
hesla, API tokeny ani jiné secrets.

Účet používá endpointy register, resend-verification, verify-code, login,
me a logout. Přihlášení nesynchronizuje žádné lokální Room záznamy.
Bearery se lokálně šifrují Android Keystore.

Před veřejnou distribucí proveď Android build a zařízení/end-to-end testy,
ověř produkční login/logout a zneplatni případný dříve zveřejněný token.
Produkční backend není součástí DEV automatického deploymentu.
