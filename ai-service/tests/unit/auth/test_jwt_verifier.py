"""RS256 JWT verification against the current Member Service token contract."""

from datetime import UTC, datetime, timedelta
from types import SimpleNamespace
from uuid import uuid4

import jwt
import pytest
from cryptography.hazmat.primitives import serialization
from cryptography.hazmat.primitives.asymmetric import rsa

from app.core import jwt_verifier
from app.core.jwt_verifier import JWTConfigurationError, verify_access_token


@pytest.fixture
def jwt_test_context(monkeypatch, tmp_path):
    """Use an isolated key pair rather than the developer's .env public key."""
    private_key = rsa.generate_private_key(
        public_exponent=65537,
        key_size=2048,
    )
    public_key = private_key.public_key().public_bytes(
        encoding=serialization.Encoding.PEM,
        format=serialization.PublicFormat.SubjectPublicKeyInfo,
    )
    key_path = tmp_path / "jwt_public_key.pem"
    key_path.write_bytes(public_key)

    settings = SimpleNamespace(
        jwt_public_key_path=str(key_path),
        jwt_issuer="fixops-member-test",
        jwt_audience="fixops-ai-test",
    )
    monkeypatch.setattr(jwt_verifier, "get_settings", lambda: settings)
    return private_key


def make_payload(
    expires_delta: timedelta = timedelta(minutes=15),
) -> dict:
    now = datetime.now(UTC)
    return {
        "sub": "10",
        "iss": "fixops-member-test",
        "aud": "fixops-ai-test",
        "iat": now,
        "exp": now + expires_delta,
        "sid": str(uuid4()),
        "memberships": [
            {
                "organizationId": 20,
                "membershipId": 30,
                "role": "USER",
            }
        ],
    }


def test_valid_jwt(jwt_test_context):
    token = jwt.encode(
        make_payload(),
        jwt_test_context,
        algorithm="RS256",
    )
    payload = verify_access_token(token)
    assert payload["sub"] == "10"
    assert payload["memberships"][0] == {
        "organizationId": 20,
        "membershipId": 30,
        "role": "USER",
    }
    assert payload["sid"]


def test_invalid_signature(jwt_test_context):
    other_private_key = rsa.generate_private_key(
        public_exponent=65537,
        key_size=2048,
    )
    token = jwt.encode(
        make_payload(),
        other_private_key,
        algorithm="RS256",
    )
    with pytest.raises(jwt.InvalidSignatureError):
        verify_access_token(token)


def test_expired_jwt(jwt_test_context):
    token = jwt.encode(
        make_payload(expires_delta=timedelta(minutes=-1)),
        jwt_test_context,
        algorithm="RS256",
    )
    with pytest.raises(jwt.ExpiredSignatureError):
        verify_access_token(token)


@pytest.mark.parametrize("missing_claim", ["sub", "sid", "memberships", "exp"])
def test_missing_required_claim(jwt_test_context, missing_claim):
    payload = make_payload()
    del payload[missing_claim]

    token = jwt.encode(
        payload,
        jwt_test_context,
        algorithm="RS256",
    )
    with pytest.raises(jwt.MissingRequiredClaimError):
        verify_access_token(token)


def test_wrong_audience(jwt_test_context):
    payload = make_payload()
    payload["aud"] = "another-service"
    token = jwt.encode(payload, jwt_test_context, algorithm="RS256")

    with pytest.raises(jwt.InvalidAudienceError):
        verify_access_token(token)


def test_missing_jwt_configuration(monkeypatch):
    settings = SimpleNamespace(
        jwt_public_key_path=None,
        jwt_issuer=None,
        jwt_audience=None,
    )
    monkeypatch.setattr(jwt_verifier, "get_settings", lambda: settings)

    with pytest.raises(JWTConfigurationError):
        verify_access_token("invalid-token")


def test_nonexistent_public_key_file_is_rejected(monkeypatch, tmp_path):
    settings = SimpleNamespace(
        jwt_public_key_path=str(tmp_path / "missing.pem"),
        jwt_issuer="fixops-member-test",
        jwt_audience="fixops-ai-test",
    )
    monkeypatch.setattr(jwt_verifier, "get_settings", lambda: settings)

    with pytest.raises(
        JWTConfigurationError,
        match="JWT public key file could not be loaded",
    ):
        verify_access_token("invalid-token")


def test_public_key_cache_reuses_bytes_and_detects_replacement(tmp_path):
    path = tmp_path / "public.pem"
    path.write_bytes(b"first")
    def load():
        stat = path.stat()
        return jwt_verifier._read_public_key(
            str(path),
            (stat.st_dev, stat.st_ino, stat.st_size, stat.st_mtime_ns, stat.st_ctime_ns),
        )
    assert load() == b"first"
    hits = jwt_verifier._read_public_key.cache_info().hits
    assert load() == b"first"
    assert jwt_verifier._read_public_key.cache_info().hits == hits + 1
    replacement = tmp_path / "replacement.pem"
    replacement.write_bytes(b"second")
    replacement.replace(path)
    assert load() == b"second"
