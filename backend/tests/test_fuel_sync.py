"""Input validation for idempotent, owner-scoped fuel sync.
Live PostgreSQL ownership and GRANT behavior must be verified in DEV before PROD use.
"""
from datetime import datetime, timezone
from uuid import uuid4

import pytest
from pydantic import ValidationError

from app.main import FuelSyncItem, FuelSyncRequest


def sample(**overrides):
    values = dict(
        id=uuid4(), vehicle_id=uuid4(), filled_at=datetime.now(timezone.utc),
        odometer_km=100, liters_milli=35000, total_price_cents=175000,
        full_tank=True, note="test",
    )
    values.update(overrides)
    return values


def test_fuel_sync_payload_accepts_local_uuid_and_milliunits():
    entry = FuelSyncItem(**sample())
    assert entry.liters_milli == 35000
    assert entry.total_price_cents == 175000


@pytest.mark.parametrize("field,value", [
    ("liters_milli", 0), ("liters_milli", -1),
    ("total_price_cents", -1), ("odometer_km", -1),
])
def test_invalid_fuel_measurements_are_rejected(field, value):
    with pytest.raises(ValidationError):
        FuelSyncItem(**sample(**{field:value}))


def test_fuel_batch_is_bounded():
    payload = FuelSyncItem(**sample())
    FuelSyncRequest(entries=[])
    with pytest.raises(ValidationError):
        FuelSyncRequest(entries=[payload] * 201)
