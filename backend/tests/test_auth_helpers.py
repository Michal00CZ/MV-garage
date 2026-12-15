"""Pure helper tests; integration tests with disposable PostgreSQL are still required."""
import hashlib
from app.main import normalized_email, digest, RegisterInput, LoginInput, VERIFY_LIFETIME, MAX_FAILURES
import pytest
from pydantic import ValidationError

def test_normalized_email():
    assert normalized_email("  Test.User@Example.COM  ") == "test.user@example.com"

def test_token_digest_never_equals_token():
    secret = "private-session-token"
    assert digest(secret) == hashlib.sha256(secret.encode()).hexdigest()
    assert digest(secret) != secret

def test_register_rejects_weak_password():
    with pytest.raises(ValidationError):
        RegisterInput(email="person@example.com", password="short")

def test_register_rejects_invalid_email():
    with pytest.raises(ValidationError):
        RegisterInput(email="not-an-email", password="a-secure-password-123")

def test_config_constants():
    assert int(VERIFY_LIFETIME.total_seconds()) == 1800
    assert MAX_FAILURES == 5


def test_registration_response_is_generic():
    from app.main import REGISTRATION_RESPONSE
    assert REGISTRATION_RESPONSE == {
        "detail": "Pokud je možné účet vytvořit, pošleme ověřovací e-mail."
    }


def test_production_disables_interactive_api_docs():
    import os
    import subprocess
    import sys

    env = {**os.environ, "APP_ENV": "production"}
    code = (
        "from app.main import app; "
        "paths = {route.path for route in app.routes}; "
        "assert '/docs' not in paths; "
        "assert '/redoc' not in paths; "
        "assert '/openapi.json' not in paths; "
        "assert '/health' in paths"
    )
    subprocess.run([sys.executable, "-c", code], env=env, check=True)

def test_registration_accepts_unicode_display_names():
    from app.main import RegisterInput
    full_name = "Žluťoučký kůň – Příliš žluťoučký"
    form = RegisterInput(
        email="unicode@example.invalid",
        password="a-strong-password-123",
        display_name=full_name,
    )
    assert form.display_name == full_name
