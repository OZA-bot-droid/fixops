"""Asset REST 응답의 데이터 구조 및 타입 검증 모델."""

from datetime import datetime
from typing import Literal

from pydantic import (
    BaseModel,
    ConfigDict,
    Field,
    field_validator,
)


class AssetResponse(BaseModel):
    """Java Asset Service의 설비 조회 응답을 검증."""

    model_config = ConfigDict(
        strict=True,            # 잘못된 응답 타입의 자동 변환 방지
        extra="ignore",
        populate_by_name=True,  # Python 내부 필드명 사용 허용
    )

    id: int = Field(gt=0, le=2**63 - 1)

    organization_id: int = Field(
        # Java의 camelCase 응답과 Python의 snake_case 연결
        alias="organizationId",
        gt=0,
        le=2**63 - 1,
    )

    complex_id: int | None = Field(
        alias="complexId",
        gt=0,
        le=2**63 - 1,
    )

    location_id: int = Field(
        alias="locationId",
        gt=0,
        le=2**63 - 1,
    )

    category_id: int = Field(
        alias="categoryId",
        gt=0,
        le=2**63 - 1,
    )

    category_name: str = Field(alias="categoryName")
    asset_code: str = Field(alias="assetCode")

    name: str
    description: str | None
    status: Literal["ACTIVE", "INACTIVE"]

    created_at: str = Field(
        alias="createdAt",
        max_length=40,
    )

    updated_at: str = Field(
        alias="updatedAt",
        max_length=40,
    )

    # @field_validator : 등록·수정 시각 형식 및 시간대 검증
    @field_validator("created_at", "updated_at")
    @classmethod
    def validate_timestamp(cls, value: str) -> str:
        """시간대 정보가 포함된 ISO 형식의 시각인지 검증."""

        parsed = datetime.fromisoformat(value)

        if parsed.utcoffset() is None:
            raise ValueError("Timestamp must include timezone")

        return value
