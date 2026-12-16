# Servisní knížka

Android podporuje standardní a vlastní katalog, několik úkonů na záznam, díly s množstvím a cenou, manuální nebo součtovou cenu, datum, km, místo a poznámku. Room service_events/actions/parts ukládá celek transakčně. Cloud GET/POST /service/catalog a GET/POST /service/sync používá UUID, owner scope a append-only replay. PostgreSQL migrace 013 zavádí service_custom_actions, service_record_actions, service_record_action_parts. Ceny API jsou v haléřích, DB decimal. Záznamy uzamčených vozidel se nepřenášejí. WORKSHOP historie je návrh pro Office; triggery 013 chrání přidávání úkonů/dílů k workshop záznamům. Úplná Office publikace a její autorizace nejsou implementovány.

Na DEV byl 16.12.2026 ověřen katalog, záznam s položkovou cenou, GET a replay bez duplicity, cleanup. Na PROD potvrzen jeden servisní záznam a úkon. Změny/mazání cloudových záznamů nejsou podporovány.
