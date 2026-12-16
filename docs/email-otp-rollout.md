# MV Garage OTP — historický postup migrace 009

> Historický záznam zavedení OTP, nikoli aktuální deployment návod. Migrace 009 je součástí 001–013, Android používá OTP a veřejné HTTPS API běží. Aktuální provoz: [deployment](../deploy/README.md). Nový živý test doručitelnosti OTP zatím není v aktuálním checkpointu doložen.

**NEMERGEOVAT do main před instalací 009.** Branch:
`feature/email-otp-verification`. Automatický backend deployment může
při chybějícím sloupci `code_hmac` selhat. Přepnutí má proto pořadí:

1. Ověřit DEV zálohu databáze a možnost obnovy.
2. Připravit pouze SQL 009 na serveru z této větve (bez deploy backendu).
3. Spustit přesně jednou migraci 009 projektovým migračním DB uživatelem,
   po kontrole cílové databáze `mv_garage_dev`.
4. Spustit databázový test 009; nemění trvalá uživatelská data.
5. Na DEV serveru v existující neveřejné `.env` nastavit
   `OTP_HMAC_SECRET` z `python3 -c 'import secrets; print(secrets.token_hex(32))'`.
   Tajemství musí být stabilní mezi deploymenty; jeho změna zneplatní
   dosud nevyužité kódy.
6. Teprve poté sloučit branch do main a sledovat backend deploy i health.
7. Otestovat registraci, reálné doručení 6 číslic, zadání
   `POST /auth/verify-code` (JSON `email` + `code`), chybný
   kód, limit 5 pokusů, expiraci 10 minut, resend po 60 s a přihlášení.

### Bezpečnost
Kód je 6místný, kryptograficky náhodný, uložený pouze jako
HMAC-SHA256 s tajným serverovým klíčem, platí 10 minut a max. 5
chybných pokusů na výzvu. Resend zneplatňuje předchozí kód.
Při ověření vznikne revokovatelná relace. Nikdy nelogovat kódy.
Rychlost registrací a resendu navíc omezit podle IP na reverse proxy,
nepovolovat veřejný HTTP provoz. Obnova hesla zatím není hotová.

### API
- `POST /auth/register` -> 202, odešle kód na e-mail.
- `POST /auth/resend-verification` -> 202, opětovně odešle kód.
- `POST /auth/verify-code` -> 200, `email` + `code` -> token.
- `POST /auth/login` a `GET /auth/me` zůstávají.
- Legacy `POST /auth/verify-email` zůstává dočasně pro staré odkazy.

Android zatím nemá zabezpečenou dostupnost API mimo LAN.
Napojení mobilního registračního formuláře je následující práce;
lokální Room data se touto změnou nepřenášejí.
