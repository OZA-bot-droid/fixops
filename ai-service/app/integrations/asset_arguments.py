"""Agent와 MCP Client에서 사용할 Asset Tool의 입력 Schema를 정의하고 검증."""

from pydantic import BaseModel, ConfigDict, Field


class AssetArgument(BaseModel):
    """Asset Tool 입력에 공통 검증 정책 적용"""
    model_config = ConfigDict(
        strict=True,
        extra="forbid"
    )


class GetAssetInfoArgument(AssetArgument):
    """특정 설비를 조회하기 위한 Tool 입력 Model."""

    assetId: int = Field(
        ge=1,
        le=2**63 - 1,
    )


class SearchAssetsArgument(AssetArgument):
    """설비 검색 조건 및 최대 조회 개수를 정의하는 Tool 입력 Model."""

    query: str = Field(
        min_length=1,
        max_length=100,
    )

    limit: int = Field(
        default=10,
        ge=1,
        le=50,
    )


_ARGUMENT_MODELS = {
    "get_asset_info": GetAssetInfoArgument,
    "search_assets": SearchAssetsArgument,
}


def validate_asset_arguments(
    name: str,
    arguments: dict,
) -> None:
    """허용된 Asset Tool인지 확인하고 입력 Schema를 검증"""

    model = _ARGUMENT_MODELS.get(name)
    if model is None:
        raise ValueError("Asset MCP tool not allowed")

    model.model_validate(arguments)
