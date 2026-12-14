"""Java BookingConfirmationVerifier와 동일한 서버 전용 서명 계약.

사용자 확인 요청을 원자적으로 선점하고 권한을 재검증한 서버에서만
호출한다. 이 모듈 자체는 사용자 확인이나 예약 실행을 수행하지 않는다.
"""
import base64
import binascii
import hashlib
import hmac
import re
from datetime import datetime

_MAX_ID = 2**63 - 1
_TTL_SECONDS = 120
# Java Character.isWhitespace (NBSP, figure space, narrow NBSP 제외)
_JAVA_WHITESPACE = frozenset(
    "\t\n\v\f\r\x1c\x1d\x1e\x1f \u1680"
    "\u2000\u2001\u2002\u2003\u2004\u2005\u2006"
    "\u2008\u2009\u200a\u2028\u2029\u205f\u3000"
)
_INSTANT = re.compile(
    r"([0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2})"
    r"(?:\.([0-9]{1,9}))?(?:Z|\+00:00)"
)


def _encode(*fields: str | None) -> bytes:
    # Java String.length()는 Unicode code point가 아닌 UTF-16 code unit 개수다.
    return "".join(
        "-1:" if value is None else f"{len(value.encode('utf-16-le')) // 2}:{value}"
        for value in fields
    ).encode("utf-8")


def _id(value: int) -> str:
    if type(value) is not int or not 0 < value <= _MAX_ID:
        raise ValueError("Invalid booking identifier")
    return str(value)


def normalize_reason(reason: str | None) -> str | None:
    if reason is None:
        return None
    if not isinstance(reason, str) or len(reason.encode("utf-16-le")) // 2 > 1000:
        raise ValueError("Invalid booking reason")
    if all(char in _JAVA_WHITESPACE for char in reason):
        return None
    # Java String.trim()은 U+0020 이하의 문자만 제거한다.
    return reason.strip("".join(chr(code) for code in range(33)))


def canonical_instant(value: str) -> str:
    """UTC 입력을 Java Instant.toString()과 같은 형식으로 정규화."""
    match = _INSTANT.fullmatch(value) if isinstance(value, str) else None
    if match is None:
        raise ValueError("Invalid booking UTC timestamp")
    base, fraction = match.groups()
    datetime.fromisoformat(base)  # 날짜 및 시각 검증
    nanos = (fraction or "").ljust(9, "0").rstrip("0")
    if nanos:
        nanos = nanos.ljust(((len(nanos) + 2) // 3) * 3, "0")
        return f"{base}.{nanos}Z"
    return f"{base}Z"


def create_schedule_hash(
    work_order_id: int, start_at: str, end_at: str, reason: str | None = None,
) -> str:
    start = canonical_instant(start_at)
    end = canonical_instant(end_at)
    # 소수점 길이가 다른 ISO 문자열은 직접 비교하지 않는다.
    def instant_key(value: str) -> tuple[str, str]:
        return value[:19], value[20:-1].ljust(9, "0") if "." in value else "000000000"

    if instant_key(end) <= instant_key(start):
        raise ValueError("Invalid booking interval")
    return hashlib.sha256(
        _encode(_id(work_order_id), start, end, normalize_reason(reason))
    ).hexdigest()


def cancel_schedule_hash(schedule_id: int, reason: str) -> str:
    normalized = normalize_reason(reason)
    if not normalized:
        raise ValueError("Cancellation reason is required")
    return hashlib.sha256(_encode(_id(schedule_id), normalized)).hexdigest()


def decode_confirmation_key(configured_key: str) -> bytes:
    try:
        key = base64.b64decode(configured_key, validate=True)
    except (ValueError, TypeError, binascii.Error):
        raise ValueError("Invalid booking confirmation key configuration") from None
    if len(key) < 32:
        raise ValueError("Invalid booking confirmation key configuration")
    return key


def sign_confirmation(
    *,
    signing_key: bytes,
    operation: str,
    actor_id: int,
    organization_id: int,
    complex_id: int | None,
    resource_id: int,
    idempotency_key: str,
    request_hash: str,
    now_seconds: int,
) -> str:
    """확인 및 인가가 완료된 서버 요청에 대해 120초 유효 증표를 생성."""
    if (
        not isinstance(signing_key, bytes) or len(signing_key) < 32
        or operation not in ("CREATE_SCHEDULE", "CANCEL_SCHEDULE")
        or not isinstance(idempotency_key, str)
        or not idempotency_key.strip() or len(idempotency_key) > 200
        or not isinstance(request_hash, str)
        or re.fullmatch(r"[0-9a-f]{64}", request_hash) is None
        or type(now_seconds) is not int or not 0 <= now_seconds < 10**12 - _TTL_SECONDS
    ):
        raise ValueError("Invalid booking confirmation input")
    expires_at = str(now_seconds + _TTL_SECONDS)
    payload = _encode(
        "FIXOPS_BOOKING_CONFIRMATION_V1", operation, _id(actor_id),
        _id(organization_id), None if complex_id is None else _id(complex_id),
        _id(resource_id), idempotency_key, request_hash, expires_at,
    )
    signature = hmac.digest(signing_key, payload, "sha256")
    encoded = base64.urlsafe_b64encode(signature).rstrip(b"=").decode("ascii")
    return f"{expires_at}.{encoded}"
