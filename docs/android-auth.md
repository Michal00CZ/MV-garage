# Android Auth — MV Garage DEV

Registration/login and six-digit OTP are accessible from **Další → Můj profil**.
Local Room vehicles and fueling records are NOT uploaded, deleted or linked by login.

API URL is a build-time Gradle property (no production URL is assumed).
In an Android Studio debug run configuration or user-level ~/.gradle/gradle.properties:

```properties
mvGarageApiUrl=http://10.10.10.10:8080
```

Alternatively: `./gradlew :app:assembleDebug -PmvGarageApiUrl=http://10.10.10.10:8080`.
Debug builds permit HTTP **only for local development**; do not use it for
real personal credentials or public networks. Release builds require HTTPS.
BuildConfig does not contain secrets. Android Keystore encrypts the session token.
App backup is disabled to avoid restoring undecryptable session data.
No refresh tokens exist on backend: session lasts seven days, then login again.

Before production: HTTPS with trusted cert, host pinning policy review, IP
rate limits, password recovery, error-specific UX, encrypted-backup strategy,
instrumented auth tests, and Android build CI. Test on LAN device and emulator.
