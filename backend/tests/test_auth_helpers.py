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
