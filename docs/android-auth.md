# Android autentizace a API

Výchozí produkční HTTPS: https://mvgarage-api.mvsoftware.cz přes Cloudflare Tunnel. Lokální DEV na LAN lze vybrat build parametrem:
```powershell
cd android
.\gradlew.bat :app:installDebug -PmvGarageApiUrl=http://10.10.10.10:8080
```
HTTP je povoleno pouze debug sestavení; pro běžný build parametr vynech. Registrace používá e-mail a 6místný OTP, resend, login, /auth/me a logout; bearer a poslední ověřený offline profil jsou šifrované přes Android Keystore. Po přihlášení probíhá synchronizace podporovaných typů dat, při existujícím serverovém i místním vozidle se nabízí sloučení s výběrem primárního vozidla. Nikdy nezveřejňuj tokeny. Aktuální stav: [synchronizace](accounts-sync.md), [akceptace](release-acceptance.md).
