# MV Garage DEV — Email Profi SMTP

> Konfigurační návod; aktuální schéma 001–013 a HTTPS jsou již nasazeny. Starší poznámky níže jsou historické; neopakuj aplikované migrace. Ověření doručitelnosti vyžaduje reálnou testovací schránku.

Sender account: `noreply@mvsoftware.cz`, provider Seznam Email Profi.
Do not put SMTP passwords in Git, issues, screenshots, or chat.
The VM already has a running API container, Compose and external .env.

## Configuration on DEV server

1. Confirm sender mailbox exists, credentials work and provider allows SMTP.
2. SSH: `ssh mvadmin@10.10.10.10`
3. Edit ONLY the existing deployment env:
   `sudo nano /opt/mvserver/mv-garage-api/.env`
4. Add or update:
   ```dotenv
   SMTP_HOST=smtp.seznam.cz
   SMTP_PORT=465
   SMTP_USER=noreply@mvsoftware.cz
   SMTP_FROM=noreply@mvsoftware.cz
   SMTP_PASSWORD=ENTER_SECRET_LOCALLY_ON_SERVER
   ```
   Do not overwrite the existing DATABASE_URL or other env variables.
5. Apply env changes by recreating the API container using the existing
   Compose deployment directory (a mere restart does NOT reload Compose env):
   ```bash
   cd /opt/mvserver/mv-garage-api
   sudo docker compose up -d --no-deps --force-recreate
   sudo docker ps --filter name=mv-garage-api-dev
   curl -fsS http://10.10.10.10:8080/health
   ```
   Check compose config carefully if the container uses a non-default
   image tag or custom Compose project. Preserve deploy script conventions.
6. Check SMTP by invoking the committed script inside running container:
   ```bash
   sudo docker exec -i mv-garage-api-dev python -c 'import os; print(
     "SMTP configured:", all(os.getenv(k) for k in
     ("SMTP_HOST","SMTP_USER","SMTP_PASSWORD","SMTP_FROM")))' 
   ```
   If the image does not include backend/scripts/test_smtp.py, use the
   inline test code in the operator guide or rebuild image through deploy.
   Never echo secret values.
7. Test delivery to an inbox you control; acceptance by SMTP does not prove
   that the recipient received the email.

## Security and limitations

- Verify the target domain's SPF, DKIM and DMARC for Email Profi.
- Legacy verification links require a configured HTTPS PUBLIC_VERIFY_URL; current Android uses OTP.
- Do not expose HTTP API to the internet. Add HTTPS reverse proxy and a
  verification UI before end-to-end registration tests.
- API still needs password reset, edge rate limiting and integration tests.
- Database migrations 001–013 are installed on existing DEV/PROD; do not reapply automatically.
- Backend changes to main may auto-deploy on the server.
