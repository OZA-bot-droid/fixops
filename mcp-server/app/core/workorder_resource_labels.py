"""Optional display labels for already-authorized WorkOrder/Booking records.

No arbitrary ID lookup Tool, global cache, or privileged credential is used.
Separate Asset API authorization is always required.
"""
import asyncio

import httpx

from app.core.delegation import DelegatedContext

_MAX_BYTES = 2 * 1024 * 1024


def _positive(value):
    return type(value) is int and 0 < value <= 2**63 - 1


def _scope_match(row, context):
    return (isinstance(row, dict) and _positive(row.get("organizationId"))
            and row["organizationId"] == context.organization_id
            and "complexId" in row and row["complexId"] == context.complex_id
            and (row["complexId"] is None or _positive(row["complexId"])))


def _name(row):
    value = row.get("name")
    return value if isinstance(value, str) and value.strip() and len(value) <= 200 else None


def _records(data, context):
    if not isinstance(data, dict):
        return []
    if isinstance(data.get("items"), list):
        rows = data["items"]
    elif isinstance(data.get("schedules"), list):
        rows = data["schedules"]
    elif isinstance(data.get("schedule"), dict):
        rows = [data["schedule"]]
    else:
        rows = [data]
    return [row for row in rows if _scope_match(row, context) and _positive(row.get("locationId"))]


async def _get(http, path, context, **params):
    async with http.stream("GET", path, headers=context.authorization_headers(),
                           params={**context.scope_params(), **params}) as response:
        if response.status_code != 200:
            return response.status_code, None
        content = bytearray()
        async for chunk in response.aiter_bytes():
            content.extend(chunk)
            if len(content) > _MAX_BYTES:
                raise ValueError("Asset response too large")
        import json
        return 200, json.loads(content)


def _index(payload, context):
    if not isinstance(payload, list):
        raise ValueError("Invalid resource list")
    result = {}
    for row in payload:
        if not _scope_match(row, context) or not _positive(row.get("id")) or row["id"] in result:
            raise ValueError("Invalid resource scope")
        result[row["id"]] = row
    return result


async def enrich_resource_labels(data, context: DelegatedContext, settings, *, transport=None):
    """Return the same result with optional labels, never weaken resource access.

    Enabled explicitly to avoid adding a new cross-service dependency to deployments
    that only require member names. A denied/failed Asset lookup returns null labels.
    """
    if not getattr(settings, "workorder_resource_labels_enabled", False):
        return data
    records = _records(data, context)
    if not records:
        return data
    for row in records:
        row["locationName"] = None
        if "assetId" in row:
            row["assetName"] = None

    try:
        origin = httpx.URL(settings.asset_service_url)
        if (origin.scheme not in {"http", "https"} or not origin.host or origin.userinfo
                or origin.query or origin.fragment or origin.path not in ("", "/")):
            return data
        # Total request budget, including household checks and asset lookup.
        async with asyncio.timeout(settings.asset_timeout_seconds):
            async with httpx.AsyncClient(base_url=origin, timeout=settings.asset_timeout_seconds,
                                         follow_redirects=False, trust_env=False,
                                         transport=transport) as http:
                status, payload = await _get(http, "/api/locations", context)
                if status == 200:
                    locations = _index(payload, context)
                    for row in records:
                        row["locationName"] = _name(locations.get(row["locationId"], {}))
                elif status == 403 and context.complex_id is not None:
                    # This is a narrower, independently authorized household endpoint,
                    # not a retry of the denied staff list. Only exact locations from
                    # authorized business records may be checked.
                    location_ids = list(dict.fromkeys(row["locationId"] for row in records))
                    if len(location_ids) <= 20:
                        for location_id in location_ids:
                            code, unit = await _get(http, "/api/locations/household-unit", context,
                                                    locationId=location_id)
                            if (code == 200 and _scope_match(unit, context)
                                    and _positive(unit.get("id")) and unit["id"] == location_id
                                    and unit.get("locationType") == "UNIT"):
                                for row in records:
                                    if row["locationId"] == location_id:
                                        row["locationName"] = _name(unit)
                            elif code == 401:
                                return data
                elif status == 401:
                    return data

                if any(_positive(row.get("assetId")) for row in records):
                    code, assets = await _get(http, "/api/assets", context)
                    if code == 200:
                        indexed = _index(assets, context)
                        for row in records:
                            asset = indexed.get(row.get("assetId")) if _positive(row.get("assetId")) else None
                            if (asset is not None and _positive(asset.get("locationId"))
                                    and asset["locationId"] == row["locationId"]):
                                row["assetName"] = _name(asset)
    except (httpx.HTTPError, ValueError, TypeError, AttributeError, TimeoutError):
        # Optional labels never block already-authorized business data.
        pass
    return data
