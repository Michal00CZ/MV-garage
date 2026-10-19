from uuid import uuid4
import os
import pytest
from pydantic import ValidationError
from app.main import VerifyCodeInput, code_hmac

def test_code_requires_exactly_six_digits():
    VerifyCodeInput(email="driver@example.com", code="001234")
    for invalid in ["12345", "1234567", "12a456", " 123456"]:
        with pytest.raises(ValidationError):
            VerifyCodeInput(email="driver@example.com", code=invalid)

def test_hmac_is_bound_to_account_and_challenge(monkeypatch):
    monkeypatch.setenv("OTP_HMAC_SECRET", "fa" * 32)
    a, b, c = uuid4(), uuid4(), uuid4()
    digest = code_hmac(a,b,"000003")
    assert len(digest)==64
    assert digest != code_hmac(a,b,"000004")
    assert digest != code_hmac(c,b,"000003")
    assert digest != code_hmac(a,c,"000003")
