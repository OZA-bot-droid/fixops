"""Inventory REST credential validation. Never print credential values."""
import re

RECIPIENTS = {
    "INVENTORY_AUTHZ_KEY": frozenset(("member", "inventory")),
    "WORKORDER_AUTHZ_KEY": frozenset(("member", "workorder")),
    "INVENTORY_WORKORDER_SERVICE_KEY": frozenset(("inventory", "workorder")),
}
OPTIONAL_RECIPIENTS = {
    "ASSET_NOTIFICATION_INTERNAL_KEY": frozenset(("member", "asset")),
    "INVENTORY_NOTIFICATION_INTERNAL_KEY": frozenset(("member", "inventory")),
    "WORKORDER_NOTIFICATION_INTERNAL_KEY": frozenset(("member", "workorder")),
    "AI_NOTIFICATION_INTERNAL_KEY": frozenset(("member", "ai")),
    "AI_WORKORDER_READ_KEY": frozenset(("ai", "workorder")),
    "MCP_SERVICE_KEY": frozenset(("ai", "mcp")),
    "WORKORDER_GRPC_SERVICE_KEY": frozenset(("workorder", "mcp")),

    # 방문 예약 사용자 최종 확인 증표 검증 키
    "WORKORDER_GRPC_CONFIRMATION_KEY": frozenset(("workorder", "ai")),
}
SCOPED_RECIPIENTS = {**RECIPIENTS, **OPTIONAL_RECIPIENTS}
MANAGED = {
    **SCOPED_RECIPIENTS,
    "ASSET_AUTHZ_KEY": frozenset(("member", "asset")),
    "AI_AUTHZ_KEY": frozenset(("member", "ai")),
    "ASSET_PROVISION_KEY": frozenset(("member", "asset")),
    "MEMBER_UNIT_INTERNAL_KEY": frozenset(("member", "asset")),
}

def validate(values, required=RECIPIENTS):
    errors = []
    required = set(required)
    if str(values.get("WORKORDER_GRPC_ENABLED", "false")).lower() == "true":
        required.add("WORKORDER_GRPC_SERVICE_KEY")
    if str(values.get("MCP_TOOLS_ENABLED", "false")).lower() == "true":
        required.add("MCP_SERVICE_KEY")
    if str(values.get("BOOKING_TOOLS_ENABLED", "false")).lower() == "true":
        required.update(("MCP_SERVICE_KEY", "AI_WORKORDER_READ_KEY", "WORKORDER_GRPC_SERVICE_KEY", "WORKORDER_GRPC_CONFIRMATION_KEY"))
        if not all(str(values.get(k, "false")).lower() == "true" for k in ("MCP_TOOLS_ENABLED", "WORKORDER_GRPC_ENABLED")):
            errors.append("BOOKING_TOOLS_ENABLED requires MCP_TOOLS_ENABLED and WORKORDER_GRPC_ENABLED")
    seen = {}
    for key in MANAGED:
        value = values.get(key, "")
        if not value:
            if key in required:
                errors.append(key + ": missing")
            continue
        if (key in required or key in OPTIONAL_RECIPIENTS) and (len(value) < 43 or value.startswith("REPLACE_")
                                or not re.fullmatch(r"[A-Za-z0-9_+/=-]+", value)):
            errors.append(key + ": invalid credential format (minimum 43 characters)")
        if value in seen and (key in SCOPED_RECIPIENTS or seen[value] in SCOPED_RECIPIENTS):
            errors.append(key + ": duplicates " + seen[value])
        if value not in seen or key in SCOPED_RECIPIENTS:
            seen[value] = key
    return errors

def scoped_environment(parent, service, values):
    env = {k:v for k,v in parent.items() if k.upper() not in MANAGED}
    for key, recipients in MANAGED.items():
        if service in recipients:
            env[key] = values.get(key, "")
    return env

def compose_mapping_errors(source):
    # Contract checker for the canonical mapping-style compose.yml.
    service = None
    in_services = False
    found = {key: set() for key in SCOPED_RECIPIENTS}
    errors = []
    for line in source.splitlines():
        if re.match(r"^\S", line):
            in_services = line.strip() == "services:"
            service = None
        if not in_services:
            continue
        match = re.match(r"^  ([\w-]+):\s*$", line)
        if match:
            service = match.group(1)
        for key in SCOPED_RECIPIENTS:
            if re.match(r"^\s+"+key+r"\s*:",line):
                found[key].add(service)
                if not re.search(r"\$\{"+key+r"(?::[-?][^}]*)?\}",line):
                    errors.append(key+": incorrect Compose source")
    for key, expected in SCOPED_RECIPIENTS.items():
        if found[key] != expected:
            errors.append(key+": unexpected Compose recipients")
    return errors
