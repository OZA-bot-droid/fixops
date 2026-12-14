"""Java Instant/Hash/HMAC로 독립 생성한 계약 테스트 벡터."""
import base64

import pytest

from app.integrations.booking_confirmation import (
    cancel_schedule_hash,
    canonical_instant,
    create_schedule_hash,
    decode_confirmation_key,
    normalize_reason,
    sign_confirmation,
)

KEY = bytes(32)  # 테스트 전용
NOW = 1797037200


def sign(operation, resource_id, request_hash, complex_id=34, key="request-001", **overrides):
    args = dict(
        signing_key=KEY, operation=operation, actor_id=66, organization_id=12,
        complex_id=complex_id, resource_id=resource_id, idempotency_key=key,
        request_hash=request_hash, now_seconds=NOW,
    )
    return sign_confirmation(**(args | overrides))


def test_create_java_vector_with_surrogate_pair():
    digest = create_schedule_hash(
        26, "2026-12-15T01:00:00.000Z", "2026-12-15T02:00:00+00:00", " 점검 🔧 ",
    )
    assert digest == "ccd01582932ffb6af2cb1d9eb86fb162dec3e311c4c3c35dbbb6a44165a34982"
    assert sign("CREATE_SCHEDULE", 26, digest) == (
        "1797037320.lnUPXpmHBBdNyzEaG27qcWMEc2aC84gguBZK4i2z8b4"
    )


def test_cancel_java_vector_without_complex():
    digest = cancel_schedule_hash(99, " 일정 변경 ")
    assert digest == "3a1ff42847d248c9e6e5180732f60b4f3e1ea49810b08fe635bb34ec0e1500b8"
    assert sign("CANCEL_SCHEDULE", 99, digest, None, "request-002") == (
        "1797037320.e_iLKnNDVjtmw3YTqSG5dG3SJ5jZz-ZKqzpcTN0zDT0"
    )


def test_fractional_seconds_java_vector():
    digest = create_schedule_hash(
        26, "2026-12-15T01:00:00.1Z", "2026-12-15T02:00:00.1234567Z", None,
    )
    assert digest == "59e46cf5992b9ec5878441bfa343943fbddcdd3a34ccc23fd319ad86db638776"
    assert sign("CREATE_SCHEDULE", 26, digest, None, "request-003") == (
        "1797037320.KzfKR7RFkIftJOu6aPB027EkWmsWoBhk4nLqYDNT4j0"
    )


@pytest.mark.parametrize("value,expected", [
    ("2026-12-15T01:00:00.000Z", "2026-12-15T01:00:00Z"),
    ("2026-12-15T01:00:00.1Z", "2026-12-15T01:00:00.100Z"),
    ("2026-12-15T01:00:00.123400Z", "2026-12-15T01:00:00.123400Z"),
    ("2026-12-15T01:00:00.1234567Z", "2026-12-15T01:00:00.123456700Z"),
])
def test_instant_canonicalization(value, expected):
    assert canonical_instant(value) == expected


@pytest.mark.parametrize("value", ["2026-02-30T01:00:00Z", "2026-12-15T01:00:00+09:00", "2026-12-15"])
def test_invalid_instant(value):
    with pytest.raises(ValueError):
        canonical_instant(value)


def test_java_reason_normalization():
    assert normalize_reason("\u2003\t") is None
    assert normalize_reason("\u00a0") == "\u00a0"
    assert normalize_reason("  점검  ") == "점검"


def test_interval_validation():
    with pytest.raises(ValueError):
        create_schedule_hash(26, "2026-12-15T01:00:00.1Z", "2026-12-15T01:00:00Z")
    with pytest.raises(ValueError):
        create_schedule_hash(26, "2026-12-15T01:00:00Z", "2026-12-15T01:00:00Z")
    with pytest.raises(ValueError):
        cancel_schedule_hash(99, " ")


@pytest.mark.parametrize("key", ["", "invalid!", base64.b64encode(bytes(16)).decode()])
def test_invalid_confirmation_key(key):
    with pytest.raises(ValueError):
        decode_confirmation_key(key)


def test_valid_key():
    assert decode_confirmation_key(base64.b64encode(KEY).decode()) == KEY


@pytest.mark.parametrize("overrides", [
    {"actor_id": 0}, {"organization_id": True}, {"complex_id": -1},
    {"signing_key": bytes(16)}, {"idempotency_key": ""},
    {"now_seconds": -1},
])
def test_invalid_signing_inputs(overrides):
    with pytest.raises(ValueError):
        sign("CREATE_SCHEDULE", 26, "a" * 64, **overrides)


def test_signature_binds_request_and_scope():
    digest = "a" * 64
    token = sign("CREATE_SCHEDULE", 26, digest)
    assert token != sign("CREATE_SCHEDULE", 26, digest, actor_id=67)
    assert token != sign("CREATE_SCHEDULE", 26, digest, 35)
    assert token != sign("CREATE_SCHEDULE", 27, digest)
    assert token != sign("CANCEL_SCHEDULE", 26, digest)
    assert token != sign("CREATE_SCHEDULE", 26, "b" * 64)
    assert token != sign("CREATE_SCHEDULE", 26, digest, key="request-002")
