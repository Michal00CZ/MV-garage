# Architektura MV Garage – stav odevzdání

```mermaid
flowchart TD
 UI[Jetpack Compose + Navigation] --> VM[GarageViewModel]
 VM --> Repo[Repository / DAO]
 Repo --> Room[(Room SQLite v13)]
 UI --> Auth[AuthClient HTTPS]
 Auth --> API[FastAPI]
 API --> PG[(PostgreSQL 17 DEV / PROD)]
 UI --> Camera[CameraX / ML Kit OCR]
 VM --> Worker[WorkManager]
 Worker --> Room
```

Android je offline-first: UI čte Room; zápisy lokálních záznamů a jejich položek jsou transakční. Stabilní UUID identifikují záznamy, mapování vehicle_local_origins propojuje lokální a serverové ID. AuthClient ukládá relaci přes Android Keystore. Backend ověřuje bearer token, vlastníka a dostupnost vozidla; mobil nemá přímý přístup k PostgreSQL.

Synchronizace má jeden mutex, izoluje chyby kategorií, kontroluje verze metadat (HTTP 409) a potvrzení servisních ID. Neznámá verze vyžaduje explicitní řešení konfliktu. Prázdné nullable texty se mapují na prázdný řetězec; engine/notes jsou NOT NULL. Serverové fuel/service zápisy jsou idempotentní append-only. Lokální editace se nepřenášejí pro nepodporované typy.

Databáze 001–013 modeluje účty, plány, vozidla, oprávnění, operace, servis, přílohy, relace, import, energii a katalog servisu. DEV a PROD mají oddělené DB/role. Budoucí Premium/Fleet, pozvánky, Office a iOS mají návrhové základy, ne kompletní uživatelský workflow. Free zachovává neaktivní vozidla bez interakce, řidiči po downgrade ztrácejí přístup; budoucí sdílený ledger vyžaduje důsledné serverové ověřování práv a testy. View není sama autorizační hranicí.

Viz [synchronizace](accounts-sync.md), [backend](../backend/README.md), [nasazení](../deploy/README.md).
