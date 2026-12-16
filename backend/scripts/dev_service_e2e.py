#!/usr/bin/env python3
"""DEV-only live service API integration test with isolated, self-cleaning fixtures.

Run as root on mv-docker-01. The test only connects to mv_garage_dev and
http://10.10.10.10:8080, never to the production API or DB.
"""
from __future__ import annotations

import hashlib
import json
import os
import secrets
import socket
import subprocess
import sys
import urllib.error
import urllib.request
import uuid
from datetime import datetime, timedelta, timezone

DB = "mv_garage_dev"
API = "http://10.10.10.10:8080"
EXPECTED_DEV_IMAGE = os.environ.get("MV_GARAGE_E2E_IMAGE", "")
OWNER_ID = str(uuid.uuid4())
VEHICLE_ID = str(uuid.uuid4())
EVENT_ID = str(uuid.uuid4())
ACTION_ID = str(uuid.uuid4())
PART_ID = str(uuid.uuid4())
TOKEN = secrets.token_urlsafe(48)
TOKEN_SHA = hashlib.sha256(TOKEN.encode("utf-8")).hexdigest()
NOW = datetime.now(timezone.utc)
EMAIL = f"mv-garage-dev-e2e-{OWNER_ID}@example.invalid"
SERVICE_NAME = "DEV E2E – Výměna oleje"

def sql(stmt: str) -> str:
    """Execute only against DEV, using psql stdin (never tokens on process argv)."""
    cmd = ["docker", "exec", "-i", "mv-postgres-dev", "psql",
           "-X", "-v", "ON_ERROR_STOP=1", "-U", "mvpostgres",
           "-d", DB, "-At"]
    result = subprocess.run(cmd, input=stmt, text=True, capture_output=True)
    if result.returncode:
        # Never log access token; the SQL only contains its one-way hash.
        raise RuntimeError(f"DEV SQL failed: {result.stderr.strip()[:1200]}")
    return result.stdout.strip()

def docker_image(container: str) -> str:
    return subprocess.check_output(
        ["docker", "inspect", "-f", "{{.Config.Image}}", container],
        text=True,
    ).strip()

def request(path: str, method: str = "GET", data: dict | None = None) -> dict:
    payload = json.dumps(data, ensure_ascii=False).encode("utf-8") if data is not None else None
    headers = {"Accept": "application/json", "Authorization": "Bearer " + TOKEN}
    if payload is not None:
        headers["Content-Type"] = "application/json; charset=utf-8"
    req = urllib.request.Request(API + path, data=payload, headers=headers, method=method)
    try:
        with urllib.request.urlopen(req, timeout=15) as result:
            if result.status != 200:
                raise RuntimeError(f"{path}: HTTP {result.status}, expected 200")
            return json.loads(result.read().decode("utf-8"))
    except urllib.error.HTTPError as ex:
        # Do not log request headers, bearer token, or credentials.
        body = ex.read(500).decode("utf-8", errors="replace")
        raise RuntimeError(f"{method} {path}: HTTP {ex.code}: {body}") from ex

def check(cond: bool, message: str) -> None:
    if not cond:
        raise AssertionError(message)

def setup() -> None:
    # All IDs and fields generated locally, with no user-controlled SQL input.
    sql(f"""BEGIN;
INSERT INTO accounts(id,email,display_name)
VALUES ('{OWNER_ID}', '{EMAIL}', 'DEV API E2E');
INSERT INTO vehicles(id,owner_account_id,name,is_primary)
VALUES ('{VEHICLE_ID}', '{OWNER_ID}', 'DEV E2E vehicle', true);
INSERT INTO account_sessions(account_id,token_sha256,expires_at)
VALUES ('{OWNER_ID}', '{TOKEN_SHA}', now() + interval '15 minutes');
COMMIT;""")

def cleanup() -> None:
    # All records are owned by the unique fixture IDs. No broad truncation or
    # cascading deletes; on errors the operator can inspect remaining fixtures.
    sql(f"""BEGIN;
DELETE FROM service_record_action_parts
 WHERE action_id IN (
   SELECT id FROM service_record_actions
   WHERE service_record_id IN (
     SELECT id FROM service_records WHERE vehicle_id = '{VEHICLE_ID}'
   )
 );
DELETE FROM service_record_actions
 WHERE service_record_id IN (
   SELECT id FROM service_records WHERE vehicle_id = '{VEHICLE_ID}'
 );
DELETE FROM service_records WHERE vehicle_id = '{VEHICLE_ID}';
DELETE FROM service_custom_actions WHERE owner_account_id = '{OWNER_ID}';
DELETE FROM account_sessions WHERE account_id = '{OWNER_ID}';
DELETE FROM vehicles WHERE id = '{VEHICLE_ID}' AND owner_account_id = '{OWNER_ID}';
DELETE FROM accounts WHERE id = '{OWNER_ID}';
COMMIT;""")
    residual = sql(f"""SELECT (
      (SELECT count(*) FROM accounts WHERE id = '{OWNER_ID}') +
      (SELECT count(*) FROM vehicles WHERE id = '{VEHICLE_ID}') +
      (SELECT count(*) FROM account_sessions WHERE account_id = '{OWNER_ID}') +
      (SELECT count(*) FROM service_custom_actions WHERE owner_account_id = '{OWNER_ID}') +
      (SELECT count(*) FROM service_records WHERE vehicle_id = '{VEHICLE_ID}')
    );""")
    check(residual == "0", "Test fixture cleanup incomplete")

def main() -> int:
    check(os.geteuid() == 0, "Run with sudo on the Debian VM")
    check(socket.gethostname().split(".")[0] == "mv-docker-01",
          "Unexpected hostname: refusing to run")
    check(sql("SELECT current_database();") == DB, "Not connected to DEV database")
    dev_image = docker_image("mv-garage-api-dev")
    prod_before = docker_image("mv-garage-api-prod")
    check(bool(EXPECTED_DEV_IMAGE), "Set MV_GARAGE_E2E_IMAGE to the reviewed DEV image")
    check(dev_image == EXPECTED_DEV_IMAGE, f"Unexpected DEV image: {dev_image}")
    print(f"DEV live service API test; backend image: {dev_image}", flush=True)

    created = False
    failure: Exception | None = None
    try:
        setup()
        created = True

        vehicle = next(v for v in request("/vehicles")["vehicles"] if v["id"] == VEHICLE_ID)
        check(vehicle["version"] >= 1, "Missing vehicle version")
        metadata = {"expected_version": vehicle["version"], "name": "DEV E2E updated vehicle",
                    "odometer_km": 123456, "engine": "", "notes": ""}
        updated = request(f"/vehicles/{VEHICLE_ID}/metadata", "POST", metadata)
        check(updated["changed"] and updated["version"] > vehicle["version"], "Metadata update failed")
        replay_meta = request(f"/vehicles/{VEHICLE_ID}/metadata", "POST", metadata)
        check(not replay_meta["changed"] and replay_meta["version"] == updated["version"], "Metadata replay failed")
        vehicle = next(v for v in request("/vehicles")["vehicles"] if v["id"] == VEHICLE_ID)
        check(vehicle["name"] == metadata["name"] and vehicle["odometer_km"] == 123456, "Metadata mismatch")
        check(vehicle["engine"] == "" and vehicle["notes"] == "", "Empty non-null metadata mismatch")
        print("PASS: authorized vehicle metadata update and replay", flush=True)

        catalog = request("/service/catalog")
        check(catalog.get("actions") == [], "Fresh service catalog must be empty")
        created_action = request("/service/catalog", "POST", {"name": SERVICE_NAME})
        check(created_action, "Service catalog create returned empty response")
        catalog_after = request("/service/catalog")
        check(any(a["name"] == SERVICE_NAME for a in catalog_after["actions"]),
              "Saved catalog item not returned by GET")
        print("PASS: authorized catalog GET/POST/GET", flush=True)

        event = {
            "id": EVENT_ID,
            "vehicle_id": VEHICLE_ID,
            "performed_at": NOW.isoformat(),
            "odometer_km": 123456,
            "place": "DEV testovací garáž",
            "note": "Dočasný integrační záznam",
            "actions": [{
                "id": ACTION_ID,
                "name": SERVICE_NAME,
                "final_price_cents": 125000,
                "manual_price": False,
                "position": 0,
                "parts": [{
                    "id": PART_ID,
                    "label": "Motorový olej",
                    "amount": "5 l",
                    "price_cents": 125000,
                    "position": 0,
                }],
            }],
        }
        created_event = request("/service/sync", "POST", {"events": [event]})
        check(created_event.get("created") == 1, "First POST must create one event")
        events = request("/service/sync").get("events", [])
        record = next((e for e in events if e.get("id") == EVENT_ID), None)
        check(record is not None, "Saved event missing from GET")
        check(record["vehicle_id"] == VEHICLE_ID, "Saved event vehicle mismatch")
        check(record["odometer_km"] == 123456, "Odometer mismatch")
        check(record["place"] == event["place"], "Place mismatch")
        check(record["note"] == event["note"], "Note mismatch")
        check(len(record["actions"]) == 1, "Service actions missing")
        action = record["actions"][0]
        check(action["final_price_cents"] == 125000, "Final price mismatch")
        check(action["parts"][0]["price_cents"] == 125000, "Part price mismatch")
        print("PASS: authorized service POST/GET with itemized prices", flush=True)

        replay = request("/service/sync", "POST", {"events": [event]})
        check(replay.get("created") == 0, "Immutable replay created a duplicate")
        print("PASS: idempotent service replay", flush=True)
    except Exception as ex:
        failure = ex
    finally:
        try:
            cleanup()
            print("PASS: test records and temporary session cleaned from DEV", flush=True)
        except Exception as ex:
            print(f"FAIL: DEV test cleanup: {ex}", file=sys.stderr, flush=True)
            if failure is None:
                failure = ex

    prod_after = docker_image("mv-garage-api-prod")
    if prod_before != prod_after and failure is None:
        failure = RuntimeError("PROD image unexpectedly changed during test")
    if failure is not None:
        print(f"DEV SERVICE E2E: FAIL - {failure}", file=sys.stderr, flush=True)
        return 1
    print("DEV SERVICE E2E: PASS", flush=True)
    print(f"PROD unchanged: {prod_after}", flush=True)
    return 0

if __name__ == "__main__":
    raise SystemExit(main())
