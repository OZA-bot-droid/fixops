# BaseModel : 데이터를 검증하는 Pydantic 클래스
# Field : 각 필드에 검증 조건을 지정하는 함수
from typing import Literal

from pydantic import BaseModel, Field, model_validator


class VerifiedUserContext(BaseModel):
    # 인증된 사용자 식별자
    # gt(Greater Than) : 지정한 값보다 커야 한다는 조건
    member_id: int = Field(gt=0)
    # 검증된 현재 조직 식별자
    organization_id: int = Field(gt=0)
    role: Literal[
        "ADMIN",
        "TECHNICIAN",
        "USER",
    ] | None = None

    account_type: Literal["PERSONAL", "HOUSEHOLD"] = Field(default="PERSONAL", exclude=True)
    occupancy_version: int = Field(default=0, ge=0, strict=True, exclude=True)

    @model_validator(mode="after")
    def validate_occupancy(self):
        if self.account_type == "HOUSEHOLD":
            if self.role != "USER" or self.occupancy_version <= 0:
                raise ValueError("Invalid household occupancy")
        elif self.occupancy_version != 0:
            raise ValueError("Invalid personal occupancy")
        return self

    def occupancy_scope(self) -> dict[str, int]:
        return {"occupancy_version": self.occupancy_version} if self.occupancy_version else {}
