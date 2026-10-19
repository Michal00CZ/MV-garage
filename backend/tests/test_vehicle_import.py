"""Validation tests for explicit vehicle import; database integration needs live staging DB."""
import pytest
from pydantic import ValidationError
from uuid import uuid4
from app.main import VehicleImportItem, VehicleImportRequest

def test_empty_vehicle_batch_rejected():
    with pytest.raises(ValidationError):
        VehicleImportRequest(vehicles=[])

def test_vehicle_requires_name_and_local_uuid():
    with pytest.raises(ValidationError):
        VehicleImportItem(local_id=uuid4(), name="")
    with pytest.raises(ValidationError):
        VehicleImportItem(local_id="not-uuid", name="Golf")

def test_vehicle_import_uses_no_implicit_default_vehicle():
    item = VehicleImportItem(local_id=uuid4(), name="My car")
    assert item.odometer_km == 0
    assert item.notes == ""
    assert item.model_year is None

def test_invalid_odometer_and_year_rejected():
    with pytest.raises(ValidationError):
        VehicleImportItem(local_id=uuid4(), name="Car", odometer_km=-1)
    with pytest.raises(ValidationError):
        VehicleImportItem(local_id=uuid4(), name="Car", model_year=1800)

def test_more_than_ten_vehicles_rejected():
    with pytest.raises(ValidationError):
        VehicleImportRequest(vehicles=[
            VehicleImportItem(local_id=uuid4(), name=str(i)) for i in range(11)
        ])
