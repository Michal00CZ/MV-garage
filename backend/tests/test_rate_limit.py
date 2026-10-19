"""Unit tests for request throttling. DB integration/concurrency tests still required."""
import ipaddress
from types import SimpleNamespace
from unittest.mock import MagicMock

import pytest
from starlette.requests import Request
from app.rate_limit import AUTH_LIMITS, WINDOW_SQL, client_ip, take_slot


def request(peer="172.19.0.4", headers=None):
    scope = {
        "type": "http", "method": "POST", "scheme": "http",
        "path": "/auth/login", "raw_path": b"/auth/login",
        "query_string": b"", "root_path": "", "server": ("test", 80),
        "client": (peer, 1234), "headers": [
            (k.lower().encode(), v.encode()) for k, v in (headers or {}).items()
        ],
    }
    return Request(scope)


def test_forwarded_client_ip_is_not_trusted_by_default(monkeypatch):
    monkeypatch.delenv("TRUSTED_PROXY_CIDRS", raising=False)
    assert client_ip(request(headers={"CF-Connecting-IP": "8.8.8.8"})) == "172.19.0.4"


def test_forwarded_client_ip_only_from_trusted_proxy(monkeypatch):
    monkeypatch.setenv("TRUSTED_PROXY_CIDRS", "172.19.0.4/32")
    assert client_ip(request(headers={"CF-Connecting-IP": "8.8.8.8"})) == "8.8.8.8"
    assert client_ip(request(peer="172.19.0.5", headers={"CF-Connecting-IP": "8.8.8.8"})) == "172.19.0.5"
    assert client_ip(request(headers={"CF-Connecting-IP": "garbage"})) is None
    assert client_ip(request()) is None


def test_invalid_proxy_configuration_rejected(monkeypatch):
    monkeypatch.setenv("TRUSTED_PROXY_CIDRS", "invalid-net")
    with pytest.raises(RuntimeError, match="TRUSTED_PROXY_CIDRS"):
        client_ip(request())


def test_all_mutating_public_auth_routes_have_limits():
    assert set(AUTH_LIMITS) == {
        "/auth/register", "/auth/resend-verification", "/auth/login",
        "/auth/verify-code", "/auth/verify-email",
    }
    assert all(maximum > 0 and window > 0 for maximum, window in AUTH_LIMITS.values())


def test_counter_query_is_atomic_and_windowed():
    assert "ON CONFLICT" in WINDOW_SQL
    assert "RETURNING attempts" in WINDOW_SQL
    assert "window_started_at" in WINDOW_SQL


def test_take_slot_uses_hashed_ip():
    from contextlib import contextmanager
    row = {"attempts": 3}
    connection = MagicMock()
    connection.execute.return_value.fetchone.return_value = row

    @contextmanager
    def connect():
        yield connection

    connection.transaction = lambda: __import__("contextlib").nullcontext()
    pool = SimpleNamespace(connection=connect)

    assert take_slot(pool, "/auth/login", "203.0.113.42", 900) == 3
    args = connection.execute.call_args.args[1]
    assert len(args[1]) == 64
    assert "203.0.113.42" not in args
