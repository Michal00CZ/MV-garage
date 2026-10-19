# MV Garage – první fáze synchronizace vozidel

Tato změna nabízí **výslovný jednosměrný import** z lokální Room databáze do účtu na serveru. **Nejde zatím o obousměrnou synchronizaci.**

- Android Profil → Přenést vozidla do účtu → potvrzení.
- Přihlášení/registrace nikdy samy neposílají vozidla.
- API: `GET /vehicles`, `POST /vehicles/import`; pouze bearer účet a jeho vozidla.
- Import mapuje `(account_id, local_id UUID) -> server vehicle_id`; opakovaný požadavek je idempotentní a nepřepisuje serverové údaje.
- Server v transakci zamyká účet a kontroluje tarif; Free = nejvýše jedno vozidlo, Premium = deset, Fleet dle kvóty.
- Lokální Room databáze se po importu nemaže ani nepřepisuje.
- Neimportuje se tankování, servis, výdaje ani přílohy. Editace již importovaných vozidel se neodesílají; stažení do jiného telefonu zatím není propojeno s Room.
- Pokud účet již má jiné vozidlo, import na Free skončí HTTP 409. Nedochází ke sloučení podle VIN nebo SPZ.

## Nasazení a testy

**Nejdříve aplikovat migraci `011_vehicle_explicit_import.sql` do DEV databáze, až poté nasadit nový DEV backend.** GitHub deployment má úmyslnou závoru `approved-migrations-tree` a sám migraci nezapne. Po ověření DEV lze totéž samostatně udělat pro PROD a vydat PROD API. Dokud PROD nemá migraci i nový image, tlačítko Android importu na produkční URL nebude fungovat.

Testovat společně: registrace -> OTP -> přihlášení -> vytvoření lokálního vozidla -> potvrzený import -> kontrola `GET /vehicles` -> stejný import podruhé bez duplikace -> odhlášení -> offline přístup k lokálním datům. Testy v CI nyní validují vstupy; integrační test s PostgreSQL a skutečný Android build zatím nebyly provedeny.
