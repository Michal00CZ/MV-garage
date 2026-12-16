# Synchronizace vozidel

GET /vehicles vrací serverové ID, local_id, metadata, dostupnost a version. POST /vehicles/import mapuje stabilní lokální UUID, POST /vehicles/primary vybírá primární vozidlo, GET/POST /vehicles/energy spravuje zdroje. POST /vehicles/{id}/metadata (také PATCH /vehicles/{id}) vyžaduje expected_version, autorizaci vlastníka a aktivní vozidlo. Opakování shodného zápisu je idempotentní; konflikt verze vrací 409. Room detailsDirty zachovává neodeslané změny; volba Ponechat místní / Přijmout server je explicitní. Neplatný VIN vrací 422, JSON null se nesmí stát textem "null". Engine a notes jsou NOT NULL a mohou být prázdné.

Aktualizace 16.12.2026: autentizované metadata GET/POST/GET prošly na DEV, PROD health a auth guard prošly; Android po instalaci a restartu zobrazil Data synchronizována. Serverové mazání vozidla a plná delegace nejsou v rozsahu. Viz [testy](testing-and-acceptance.md).
