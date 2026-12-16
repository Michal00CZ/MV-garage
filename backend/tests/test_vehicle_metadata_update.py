"""Versioned metadata updates: validate input and safe idempotent replay."""
import pytest
from uuid import uuid4
from pydantic import ValidationError
from app.main import VehicleMetadataUpdate, vehicle_metadata_matches

def payload(**changes):
    values = {"expected_version": 2, "name": "Golf", "odometer_km": 12345}
    values.update(changes)
    return VehicleMetadataUpdate(**values)

def test_update_rejects_bad_vin_and_empty_name():
    with pytest.raises(ValidationError):
        payload(vin="INVALID")
    with pytest.raises(ValidationError):
        payload(name="   ")
    with pytest.raises(ValidationError):
        payload(odometer_km=-1)

def test_update_preserves_all_metadata_and_normalizes_vin():
    item = payload(vin="wvwzzz1kz6w123456", notes="Offline poznámka")
    assert item.vin == "WVWZZZ1KZ6W123456"
    assert item.notes == "Offline poznámka"
    assert item.expected_version == 2

def test_identical_replay_does_not_create_version_conflict():
    item = payload()
    stored = {key: getattr(item, key) for key in
              ("name", "make", "model", "model_year", "vin",
               "registration_plate", "odometer_km", "engine", "notes")}
    stored.update({"make": None, "model": None, "vin": None})
    assert vehicle_metadata_matches(stored, item)
    stored["odometer_km"] = 12346
    assert not vehicle_metadata_matches(stored, item)

def test_missing_expected_version_is_not_accepted():
    with pytest.raises(ValidationError):
        VehicleMetadataUpdate(name="Golf", odometer_km=12345)

# Endpoint-level tests with an isolated fake transaction; no production DB needed.
from contextlib import nullcontext
from fastapi import HTTPException
from app.main import app, update_vehicle_metadata

class FakeCursor:
    def __init__(self, value):
        self.value = value
    def fetchone(self):
        return self.value

class FakeConnection:
    def __init__(self, row, enabled=True, owner_id="owner"):
        self.row = dict(row) if row is not None else None
        self.enabled = enabled
        self.owner_id = owner_id
        self.updates = 0

    def __enter__(self):
        return self
    def __exit__(self, *args):
        return False
    def transaction(self):
        return nullcontext()

    def execute(self, query, values):
        if "SELECT id,version,name" in query:
            return FakeCursor(self.row if values[1] == self.owner_id else None)
        if "SELECT owner_can_interact" in query:
            return FakeCursor({"owner_can_interact": self.enabled})
        if "UPDATE vehicles SET" in query:
            # Match migration 011: engine and notes are NOT NULL, even when empty.
            assert values[7] is not None, "engine must not be NULL"
            assert values[8] is not None, "notes must not be NULL"
            self.row.update(zip(("name", "make", "model", "model_year", "vin",
                                 "registration_plate", "odometer_km", "engine", "notes"), values[:9]))
            self.updates += 1
            self.row["version"] += 1
            return FakeCursor({"version": self.row["version"]})
        raise AssertionError("Unexpected SQL query")

class FakePool:
    def __init__(self, conn):
        self.conn = conn
    def connection(self):
        return self.conn

def persisted(**changes):
    values = {"version": 4, "name": "Golf", "make": None,
        "model": None, "model_year": None, "vin": None,
        "registration_plate": None, "odometer_km": 12345,
        "engine": "", "notes": ""}
    values.update(changes)
    return values

def test_update_rejects_stale_version_without_changing_data(monkeypatch):
    conn = FakeConnection(persisted())
    monkeypatch.setattr(app.state, "pool", FakePool(conn), raising=False)
    with pytest.raises(HTTPException) as exc:
        update_vehicle_metadata(uuid4(), payload(expected_version=3, name="Nový název"),
                                user={"id": "owner"})
    assert exc.value.status_code == 409
    assert conn.updates == 0

def test_update_is_idempotent_when_client_retries_a_lost_response(monkeypatch):
    conn = FakeConnection(persisted())
    monkeypatch.setattr(app.state, "pool", FakePool(conn), raising=False)
    result = update_vehicle_metadata(uuid4(), payload(expected_version=3),
                                     user={"id": "owner"})
    assert result == {"changed": False, "version": 4}
    assert conn.updates == 0

def test_update_is_owner_only_and_denies_locked_vehicles(monkeypatch):
    conn = FakeConnection(persisted())
    monkeypatch.setattr(app.state, "pool", FakePool(conn), raising=False)
    with pytest.raises(HTTPException) as exc:
        update_vehicle_metadata(uuid4(), payload(expected_version=4, name="New"),
                                user={"id": "attacker"})
    assert exc.value.status_code == 404
    conn.enabled = False
    with pytest.raises(HTTPException) as exc:
        update_vehicle_metadata(uuid4(), payload(expected_version=4, name="New"),
                                user={"id": "owner"})
    assert exc.value.status_code == 403
    assert conn.updates == 0

def test_update_applies_matching_version_once(monkeypatch):
    conn = FakeConnection(persisted())
    monkeypatch.setattr(app.state, "pool", FakePool(conn), raising=False)
    result = update_vehicle_metadata(uuid4(), payload(expected_version=4, name="Nový název"),
                                     user={"id": "owner"})
    assert result == {"changed": True, "version": 5}
    assert conn.updates == 1


def test_update_accepts_empty_engine_and_notes(monkeypatch):
    conn = FakeConnection(persisted(engine="1.6", notes="Old"))
    monkeypatch.setattr(app.state, "pool", FakePool(conn), raising=False)
    result = update_vehicle_metadata(uuid4(), payload(expected_version=4, engine="", notes=""),
                                     user={"id": "owner"})
    assert result == {"changed": True, "version": 5}
    assert conn.row["engine"] == ""
    assert conn.row["notes"] == ""
