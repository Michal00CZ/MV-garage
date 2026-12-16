# MV Garage – Registrace a výpadek Cloudflare Tunnel

## Diagnostika

Android používá adresu z BuildConfig `AUTH_BASE_URL` (výchozí:
`https://mvgarage-api.mvsoftware.cz`). Při registraci zobrazená anglická hláška
"The host is configured as a Cloudflare Tunnel, but Cloudflare is currently
unable to reach it" znamená, že Cloudflare nemá zdravý konektor tunelu.
**Není to chyba hesla, e-mailu ani české diakritiky.** Typický stav je
Cloudflare error 1033 / HTTP 530. Nefunkční tunel nelze napravit
úpravou Android aplikace.

Aplikace nyní zobrazuje srozumitelnou českou chybu, neukazuje HTML odpověď
proxy, umožňuje otestovat dostupnost API a pokračovat bez registrace s
lokálními daty. Registrace se dokončí až po obnovení infrastruktury.

## Bezpečný postup pro správce infrastruktury

1. Z počítače ověř veřejný endpoint:

   ```powershell
   curl.exe -i --max-time 15 https://mvgarage-api.mvsoftware.cz/health
   ```

   Správný výsledek je úspěšná JSON odpověď z API. Cloudflare HTML s 1033
   potvrzuje výpadek tunelu.

2. Na **serveru, který skutečně provozuje daný Cloudflare Tunnel**
   (ne automaticky na databázovém nebo DEV serveru), zkontroluj:

   ```bash
   systemctl is-active cloudflared
   sudo systemctl status cloudflared --no-pager -l
   sudo journalctl -u cloudflared -n 100 --no-pager
   ```

   Pokud běží cloudflared v Dockeru, místo systemd zkontroluj
   příslušný kontejner a jeho logy. Nikdy nezobrazuj nebo nesdílej
   tokeny, credentials JSON ani soukromé certifikáty.

3. V Cloudflare Zero Trust → Networks → Tunnels ověř stav konektoru
   (**Healthy**) a mapování veřejného hostname na interní službu.
   Ověř, že původní API na odpovídajícím originu vrací `/health`.
   Rozlišuj 1033 (Cloudflare nenajde konektor) od 502 (konektor
   nedosáhne origin).

4. Pokud je konektor **prokazatelně** nefunkční a je spravován systemd,
   správce ho může bezpečně restartovat a sledovat logy:

   ```bash
   sudo systemctl restart cloudflared
   sudo systemctl status cloudflared --no-pager -l
   ```

   Nejprve ověř, že to neovlivní jiné služby používající stejný tunel.
   Neprováděj naslepo DNS změny ani nasazení SQL migrací.

5. Zopakuj kontrolu veřejného `/health`. Teprve poté testuj registraci
   pomocí samostatného testovacího účtu a doručení ověřovacího kódu.

## Diakritika a klávesnice

Formuláře používají `hintLocales = LocaleList("cs-CZ")` a nenahrazují
znaky bez diakritiky. Pokud emulátor stále píše pouze ASCII, musí být
**v samotném emulátoru** aktivní české rozložení softwarové či hardwarové
klávesnice: Nastavení → Systém → Klávesnice → Klávesnice na obrazovce →
Gboard → Jazyky → Přidat češtinu. Konkrétní názvy se podle Androidu liší.
Na Windows má emulátor případně zapnuté přímé používání fyzické klávesnice,
jejíž rozložení určuje hostitelský systém. Testuj také dlouhé podržení
písmene na softwarové klávesnici. `hintLocales` je doporučení pro IME,
nemůže uživateli násilně změnit systémové rozložení.

## Ověření opravy

- Registrace při výpadku: zobrazí se **česká** hláška, zůstává formulář
  a lokální data, lze pokračovat bez účtu.
- Registrace při funkčním tunelu: přijde ověřovací kód a účet lze ověřit.
- Název `Žluťoučký kůň – Příliš žluťoučký` lze zadat, uložit
  a zobrazit po restartu.
- Připomínka pouze podle km (např. `11 000`): datum lze ponechat prázdné.
- Připomínka pouze podle data: tachometr lze ponechat prázdný.
- Opakování v měsících může být použito i pro prvotní km připomínku,
  opakování v km i pro prvotní datumovou připomínku.
- Bez data **i** bez km je nutná vysvětlující validační hláška.
