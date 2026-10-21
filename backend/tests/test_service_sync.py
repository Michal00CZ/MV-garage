"""Service sync validation; PostgreSQL access checks require DEV integration tests."""
from datetime import datetime, timezone
from uuid import uuid4

import pytest
from pydantic import ValidationError

from app.main import ServiceActionInput, ServiceEventInput, ServicePartInput, ServiceSyncInput


def example_action(**kwargs):
    values = dict(id=uuid4(), name="Výměna motorového oleje",
                  final_price_cents=125000, manual_price=False, position=0,
                  parts=[ServicePartInput(id=uuid4(), label="Olej", amount="5 l",
                                          price_cents=125000, position=0)])
    values.update(kwargs)
    return ServiceActionInput(**values)


def example_event(**kwargs):
    values = dict(id=uuid4(), vehicle_id=uuid4(),
                  performed_at=datetime.now(timezone.utc), odometer_km=150000,
                  place="Dílna", note="", actions=[example_action()])
    values.update(kwargs)
    return ServiceEventInput(**values)


def test_itemized_and_manual_price_modes():
    x = example_action()
    assert x.final_price_cents == 125000
    y = example_action(manual_price=True, final_price_cents=119900)
    assert y.final_price_cents == 119900


@pytest.mark.parametrize("action", [
    {"final_price_cents": -1},
    {"position": -1},
    {"name": ""},
])
def test_invalid_action(action):
    with pytest.raises(ValidationError):
        example_action(**action)


def test_item_without_price_is_allowed():
    p = ServicePartInput(id=uuid4(), label="Rozvodový řemen", position=0)
    assert p.price_cents is None


def test_zero_and_missing_prices_are_distinct():
    assert example_action(final_price_cents=0).final_price_cents == 0
    assert example_action(final_price_cents=None).final_price_cents is None


def test_service_batch_limit_and_date_validation():
    event = example_event()
    assert len(ServiceSyncInput(events=[event]).events) == 1
    with pytest.raises(ValidationError):
        ServiceSyncInput(events=[event] * 51)
    with pytest.raises(ValidationError):
        example_event(odometer_km=-1)
