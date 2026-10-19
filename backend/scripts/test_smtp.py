#!/usr/bin/env python3
"""One-off test of SMTP delivery, not of the registration workflow.

Run inside the already-configured API container; credentials come from its
environment. No password or token is logged or placed in command arguments.
"""
import argparse
import os
import smtplib
import ssl
from email.message import EmailMessage

def main():
    parser = argparse.ArgumentParser(description="Test MV Garage outbound SMTP")
    parser.add_argument("--to", required=True, help="Address receiving the test")
    args = parser.parse_args()
    host = os.environ.get("SMTP_HOST")
    sender = os.environ.get("SMTP_FROM")
    username = os.environ.get("SMTP_USER")
    password = os.environ.get("SMTP_PASSWORD")
    if not all((host, sender, username, password)):
        raise SystemExit("Missing SMTP_HOST, SMTP_FROM, SMTP_USER or SMTP_PASSWORD")
    msg = EmailMessage()
    msg["From"] = sender
    msg["To"] = args.to
    msg["Subject"] = "MV Garage DEV - test odesílání"
    msg.set_content("Toto je test doručení z vývojového serveru MV Garage.\n")
    with smtplib.SMTP_SSL(
        host, int(os.environ.get("SMTP_PORT", "465")),
        timeout=15, context=ssl.create_default_context()
    ) as smtp:
        smtp.login(username, password)
        smtp.send_message(msg)
    print("SMTP server accepted message for delivery; inbox receipt not confirmed.")

if __name__ == "__main__":
    main()
