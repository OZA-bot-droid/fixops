"""Transport-only delegation; downstream services must validate JWT and live grants."""
from dataclasses import dataclass, field
import hmac
import re
from collections.abc import Mapping

_MAX_ID = 2**63 - 1

@dataclass(frozen=True)
class DelegatedContext:
    access_token: str = field(repr=False)
    organization_id: int
    complex_id: int | None

    def authorization_headers(self) -> dict[str, str]:
        return {"Authorization": "Bearer " + self.access_token}

    def scope_params(self) -> dict[str, int]:
        result = {"organizationId": self.organization_id}
        if self.complex_id is not None:
            result["complexId"] = self.complex_id
        return result

def _positive_id(value: str) -> int:
    if not re.fullmatch(r"[0-9]{1,19}", value):
        raise ValueError("Invalid scope")
    number = int(value)
    if not 0 < number <= _MAX_ID:
        raise ValueError("Invalid scope")
    return number

def parse_delegation(headers: Mapping[str, str] | None, service_key: str) -> DelegatedContext | None:
    """Reject malformed or ambiguous credentials without disclosing their values."""
    if headers is None or not isinstance(service_key, str):
        return None
    incoming = {}
    try:
        for name, value in headers.items():
            if not isinstance(name, str) or not isinstance(value, str):
                return None
            name = name.lower()
            if name in incoming:
                return None
            incoming[name] = value
        supplied = incoming.get("x-fixops-mcp-key", "")
        if (service_key.startswith("REPLACE_") or len(service_key.encode("utf-8")) < 43
                or not hmac.compare_digest(service_key.encode("utf-8"), supplied.encode("utf-8"))):
            return None
        bearer = incoming.get("authorization", "")
        if not re.fullmatch(r"Bearer [A-Za-z0-9._~+/=-]+", bearer):
            return None
        org = _positive_id(incoming.get("x-organization-id", ""))
        raw_complex = incoming.get("x-complex-id", "")
        complex_id = _positive_id(raw_complex) if raw_complex else None
        return DelegatedContext(bearer[7:], org, complex_id)
    except (AttributeError, TypeError, ValueError, UnicodeError):
        return None
