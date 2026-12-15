"""Versioned metadata updates: validate input and safe idempotent replay."""
import pytest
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
