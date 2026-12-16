# Připomínky a přílohy

## Android
Servisní připomínka má datum, tachometr nebo obojí, předstih, volitelný interval a stav splnění. Room ukládá pravidla a WorkManager kontroluje splatnost offline přibližně denně a při změně nájezdu. Přesná hodina oznámení není garantována; na Android 13+ uživatel musí povolit notifikace. Tachometr je ručně evidovaný údaj, telefon nezná nájezd vozidla automaticky.

Dokumenty vozidla (PDF/JPG/PNG do 20 MB) se ukládají do privátního úložiště aplikace a metadata do Room. CameraX nebo galerie umožňují přidat obrazové přílohy. FileProvider poskytuje soubor oprávněnému prohlížeči. Účtenky tankování mají samostatnou synchronizaci a limit 5 MB; cloud dokumentů a fotografií vozidel není implementován.

## Serverový návrh 005
Databázové vazby a composite FK brání propojení příloh s jiným vozidlem. Cloudové soubory mají budoucí soukromé storage keys, autorizaci a časově omezené odkazy; sdílení řidičům vyžaduje Premium, aktivní přístup a DOCUMENT_READ. Serverové připomínky a obecná synchronizace příloh zůstávají budoucí etapou.

Viz [uživatelský návod](user-guide.md), [testovací plán](testing-and-acceptance.md).
