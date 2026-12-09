"""읽기 전용 Asset MCP Tool의 응답 Contract 및 데이터 정합성을 검증."""

from datetime import datetime, UTC
from typing import Literal

from pydantic import (
    BaseModel,
    ConfigDict,
    Field,
    field_validator,
)


ALLOWED_ASSET_TOOLS = frozenset({
    "get_asset_info",
    "search_assets",
})


class ContractModel(BaseModel):
    """Asset 응답 Model에 공통 검증 정책을 적용"""

    model_config = ConfigDict(
        strict=True,
        extra="ignore",
    )


class AssetMeta(ContractModel):
    """Asset 조회 결과의 출처 및 조회 시각 정보"""

    sourceService: Literal["asset"]
    resourceId: str = Field(min_length=1, max_length=100)
    checkedAt: str = Field(min_length=1, max_length=64)
    visibility: Literal["organization", "complex"]


class Asset(ContractModel):
    """Asset Tool에서 반환하는 개별 설비 정보"""

    id: int = Field(gt=0)
    organizationId: int = Field(gt=0)
    complexId: int | None = Field(gt=0)
    locationId: int = Field(gt=0)
    categoryId: int = Field(gt=0)

    categoryName: str = Field(max_length=200)
    assetCode: str = Field(max_length=200)
    name: str = Field(max_length=200)
    description: str | None = Field(max_length=200)

    status: Literal["ACTIVE", "INACTIVE"]

    createdAt: str = Field(max_length=200)
    updatedAt: str = Field(max_length=200)

    descriptionTruncated: Literal[True] | None = None
    truncated: bool

    @field_validator("createdAt", "updatedAt")
    @classmethod
    def validate_timestamp(cls, value: str) -> str:
        """설비 등록 및 수정 시각의 형식과 시간대 정보를 검증"""

        parsed = datetime.fromisoformat(value)
        if parsed.utcoffset() is None:
            raise ValueError("Asset timestamp requires timezone")

        return value


class AssetSearchPage(ContractModel):
    """설비 검색 결과 및 출력 제한 정보를 정의."""

    assets: list[Asset] = Field(max_length=50)
    resourceIds: list[str] = Field(max_length=50)
    count: int = Field(ge=0, le=50)
    truncated: bool


def _validate_asset_scope(
    asset: Asset,
    organization_id: int,
    complex_id: int | None,
) -> None:
    """설비가 인증된 사용자의 조직·단지 범위에 속하는지 검증"""

    if (
        asset.organizationId != organization_id
        or asset.complexId != complex_id
    ):
        raise ValueError("Inconsistent asset scope")

    if asset.descriptionTruncated and not asset.truncated:
        raise ValueError("Inconsistent asset truncation")


def validate_asset_response(
    name: str,
    arguments: dict,
    payload: dict,
    *,
    organization_id: int,
    complex_id: int | None,
) -> dict:
    """Asset Tool 응답 Schema와 요청·응답 간 정합성을 검증."""

    if payload["toolName"] != name:
        raise ValueError("Mismatched asset tool")

    if payload["ok"] is False:
        return payload

    body = payload["data"]

    # 출처 및 조회 시각 검증
    meta = AssetMeta.model_validate(body)

    checked = datetime.fromisoformat(meta.checkedAt)

    if checked.utcoffset() is None:
        raise ValueError("Asset timestamp requires timezone")

    meta.checkedAt = (
        checked.astimezone(UTC)
        .isoformat()
        .replace("+00:00", "Z")
    )

    # 인증된 조회 범위와 Source visibility 일치 여부 검증
    expected_visibility = (
        "complex"
        if complex_id is not None
        else "organization"
    )

    if meta.visibility != expected_visibility:
        raise ValueError("Inconsistent asset visibility")

    if name == "get_asset_info":

        data = Asset.model_validate(body)

        _validate_asset_scope(
            data,
            organization_id,
            complex_id,
        )

        if (
            data.id != arguments["assetId"]
            or meta.resourceId != f"asset:{data.id}"
        ):
            raise ValueError("Inconsistent asset detail response")

        result = data.model_dump()

        if data.descriptionTruncated is None:
            result.pop("descriptionTruncated", None)

    elif name == "search_assets":

        data = AssetSearchPage.model_validate(body)

        requested_complex_id = arguments.get("complexId")

        if (
            requested_complex_id is not None
            and requested_complex_id != complex_id
        ):
            raise ValueError("Inconsistent requested complex")

        asset_ids = [
            asset.id
            for asset in data.assets
        ]

        if (
            meta.resourceId != "asset:list"
            or data.count != len(data.assets)
            or data.count > arguments.get("limit", 10)
            or len(set(asset_ids)) != data.count
            or data.resourceIds != [
                str(asset_id)
                for asset_id in asset_ids
            ]
        ):
            raise ValueError("Inconsistent asset search response")

        if (
                any(asset.truncated for asset in data.assets)
                and not data.truncated
        ):
            raise ValueError("Inconsistent asset search truncation")

        for asset in data.assets:
            _validate_asset_scope(
                asset,
                organization_id,
                complex_id,
            )

        result = data.model_dump()

        for item in result["assets"]:
            if item["descriptionTruncated"] is None:
                item.pop("descriptionTruncated")

    else:
        raise ValueError("Unknown asset tool")

    return {
        "ok": True,
        "data": {
            **result,
            **meta.model_dump(),
        },
        "toolName": name,
        "traceId": payload["traceId"],
    }
