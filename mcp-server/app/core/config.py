from functools import lru_cache
from pathlib import Path

from pydantic import Field
from pydantic_settings import BaseSettings, SettingsConfigDict

PROJECT_ROOT = Path(__file__).resolve().parents[3]
ENV_FILE = PROJECT_ROOT / ".env"

class Settings(BaseSettings):
    otel_enabled: bool = False
    otel_exporter_otlp_traces_endpoint: str = "http://localhost:4318/v1/traces"

    mcp_service_key: str = Field(default="", repr=False)
    workorder_grpc_enabled: bool = False
    booking_tools_enabled: bool = False
    workorder_resource_labels_enabled: bool = False
    inventory_timeout_seconds: float = Field(default=3.0, gt=0)
    asset_timeout_seconds: float = Field(default=3.0, gt=0)

    asset_service_url: str = Field(default="http://localhost:8082")
    workorder_service_url: str = Field(default="http://localhost:8083")
    inventory_service_url: str = Field(default="http://localhost:8084")

    # gt(greater than) : 지정한 값보다 커야 함
    http_timeout: float = Field(default=5.0, gt=0)


    # =====================================
    # WorkOrder gRPC 설정
    # =====================================

    workorder_grpc_target: str = Field(
        default="127.0.0.1:9093"
    )

    workorder_grpc_service_key: str = Field(
        default="",
        repr=False,
    )

    workorder_grpc_timeout_seconds: float = Field(
        default=2.0,
        gt=0,
    )

    model_config = SettingsConfigDict(
        env_file=ENV_FILE,
        env_file_encoding="utf-8",
        extra="ignore",
    )

@lru_cache
def get_settings() -> Settings:
    return Settings()