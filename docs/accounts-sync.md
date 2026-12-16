# Účty a synchronizace – aktuální stav

Host používá Room bez přihlášení. Účet používá e-mail/OTP, bearer relaci a šifrovaný offline profil. Přihlášení umožňuje synchronizaci; při existujícím serverovém i lokálním vozidle je nabídnuto sloučení s výběrem primárního vozidla. UUID a mapování importu zamezují duplicitám. Aplikace nesmí spojovat různé účty ani odemykat vozidlo kvůli synchronizaci.

| Typ | Aktuální cloud |
|---|---|
| Vozidla, metadata, energie | Ano, verzované metadata |
| Tankování a účtenky | Ano, append-only |
| Servis, úkony, díly, katalog | Ano, append-only |
| Příjmy, výdaje, dokumenty, připomínky, foto vozidla | Lokální |

Při návratu ověřené sítě, startu, resume a uložení podporovaného záznamu se spouští synchronizace serializovaná mutexem. Chyby oblastí jsou izolované. Při HTTP 409 zůstávají lokální změny, v detailu vozidla se volí místní nebo serverová verze. Neznámá verze se nesmí nahradit bez souhlasu uživatele. `MVGarageSync` loguje pouze počty local/eligible/unlinked/ownerMismatch/locked/catalog. Úspěch servisu vyžaduje přítomnost odeslaných ID v GET. SQL `SELECT FOR UPDATE` u účtenek vyžaduje UPDATE grant.

## Tarifní návrh
Guest Free/Account Free: jedno primární vozidlo; Premium: 10 vozidel a 5 osob včetně vlastníka; Fleet: placená kvóta vozidel a neomezení řidiči. Po downgrade jsou neprioritní vozidla uzamčena a pozvaní řidiči ztrácejí přístup, data zůstávají. Řidičské záznamy patří do jednoho ledgeru vozidla; viditelnost podle grantů. Kompletní fakturace, pozvánky, externí zálohování Google Drive/iCloud a generický mutation outbox nejsou dokončeny. Backend musí vynucovat vlastnictví a tarif při každé operaci.
