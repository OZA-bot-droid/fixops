from datetime import UTC, datetime, timedelta
from types import SimpleNamespace
from uuid import uuid4

import jwt
import pytest
from cryptography.hazmat.primitives import serialization
from cryptography.hazmat.primitives.asymmetric import rsa
from fastapi import Depends, FastAPI
from fastapi.testclient import TestClient

from app.api.dependencies.authentication import require_verified_user
from app.core import jwt_verifier
from app.schemas.auth import VerifiedUserContext

app = FastAPI()


@app.get("/protected")
def protected(
    user: VerifiedUserContext = Depends(require_verified_user),
):
    return user.model_dump()


@pytest.fixture
def signed_token(monkeypatch, tmp_path):
    private_key = rsa.generate_private_key(
        public_exponent=65537,
        key_size=2048,
    )

    public_key = private_key.public_key().public_bytes(
        encoding=serialization.Encoding.PEM,
        format=serialization.PublicFormat.SubjectPublicKeyInfo,
    )

    key_file = tmp_path / "public_key.pem"
    key_file.write_bytes(public_key)

    monkeypatch.setattr(
        jwt_verifier,
        "get_settings",
        lambda: SimpleNamespace(
            jwt_public_key_path=str(key_file),
            jwt_issuer="fixops-auth",
            jwt_audience="fixops-api",
        ),
    )

    def issue(memberships=None, extra_claims=None):
        now = datetime.now(UTC)

        return jwt.encode(
            {
                "sub": "10",
                "iss": "fixops-auth",
                "aud": ["fixops-api"],
                "iat": now,
                "exp": now + timedelta(minutes=15),
                "sid": str(uuid4()),
                **(extra_claims or {}),
                "memberships": (
                    memberships
                    if memberships is not None
                    else [
                        {
                            "organizationId": 20,
                            "membershipId": 30,
                            "role": "TECHNICIAN",
                        }
                    ]
                ),
            },
            private_key,
            algorithm="RS256",
        )

    return issue


def test_missing_token_returns_401():
    response = TestClient(app).get(
        "/protected",
        headers={"X-Organization-Id": "20"},
    )

    assert response.status_code == 401


def test_valid_member_jwt(signed_token):
    response = TestClient(app).get(
        "/protected",
        headers={
            "Authorization": f"Bearer {signed_token()}",
            "X-Organization-Id": "20",
        },
    )

    assert response.status_code == 200
    assert response.json() == {
        "member_id": 10,
        "organization_id": 20,
        "role": "TECHNICIAN",
    }


def test_other_organization_returns_403(signed_token):
    response = TestClient(app).get(
        "/protected",
        headers={
            "Authorization": f"Bearer {signed_token()}",
            "X-Organization-Id": "99",
        },
    )

    assert response.status_code == 403


def test_invalid_role_returns_403(signed_token):
    token = signed_token([
        {
            "organizationId": 20,
            "membershipId": 30,
            "role": "INVALID_ROLE",
        }
    ])

    response = TestClient(app).get(
        "/protected",
        headers={
            "Authorization": f"Bearer {token}",
            "X-Organization-Id": "20",
        },
    )

    assert response.status_code == 403


def test_household_token_is_denied_until_scope_is_fully_enabled(signed_token):
    token = signed_token(
        [{"organizationId": 20, "membershipId": 30, "role": "USER"}],
        {"account_type": "HOUSEHOLD", "occupancy_version": 2},
    )
    response = TestClient(app).get(
        "/protected",
        headers={"Authorization": f"Bearer {token}", "X-Organization-Id": "20"},
    )
    assert response.status_code == 403
