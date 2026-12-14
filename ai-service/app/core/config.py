"""AI runtime configuration.

Settings are loaded when get_settings() is called, not during import of this
module. This keeps schema-only tooling independent of live LLM credentials.
"""

from functools import lru_cache
from pathlib import Path

from pydantic import Field
from pydantic_settings import BaseSettings, SettingsConfigDict

PROJECT_ROOT = Path(__file__).resolve().parents[3]
ENV_FILE = PROJECT_ROOT / ".env"

class DatabaseSettings(BaseSettings):
    db_host: str = Field(default="127.0.0.1")
    db_port: int = Field(default=5432, gt=0, le=65535)
    db_name: str = Field(default="ai_db")
    db_user: str = Field(default="ai_app")
    db_password: str = Field(validation_alias="AI_DB_PASSWORD", repr=False)

    model_config = SettingsConfigDict(
        env_file=ENV_FILE,
        extra="ignore",
        env_file_encoding="utf-8",
    )


class TelemetrySettings(BaseSettings):
    otel_enabled: bool = Field(default=False)
    otel_exporter_otlp_traces_endpoint: str = Field(default="http://localhost:4318/v1/traces")

    model_config = SettingsConfigDict(
        env_file=ENV_FILE,
        extra="ignore",
        env_file_encoding="utf-8",
    )


# BaseSettings : 환경변수에서 값을 읽어 Python 객체로 만들어 주는 클래스
class Settings(BaseSettings):
    # OpenAI
    # BaseSettings는 기본적으로 필드명에 대응하는 대문자 환경변수를 읽을 수 있음
    # 대소문자 구분이 기본적으로 비활성화
    openai_api_key: str = Field(repr=False)
    openai_model: str

    # MCP
    mcp_server_url: str = Field(default="http://localhost:8090/mcp")
    mcp_timeout_seconds: float = Field(default=30.0, gt=0, le=60)
    mcp_http_timeout_seconds: float = Field(default=25.0, gt=0, le=60)

    # 실제 업무 Tool 인증 계약 완료 전에는 비활성화
    mcp_tools_enabled: bool = False
    booking_tools_enabled: bool = False
    booking_confirmation_enabled: bool = False
    workorder_grpc_confirmation_key: str = Field(default="", repr=False)
    mcp_service_key: str = Field(default="", repr=False)

    # Agent 실행 설정
    agent_recursion_limit: int = Field(default=16, ge=4, le=50)
    agent_timeout_seconds: int = Field(default=120, ge=10, le=180)
    agent_model_call_limit: int = Field(default=6, ge=1, le=25)
    agent_tool_call_limit: int = Field(default=10, ge=1, le=50)
    agent_input_token_budget: int = Field(default=24000, ge=1000, le=100000)

    rag_min_similarity: float = Field(default=0.3, ge=-1.0, le=1.0)

    # Member Service 내부 권한 검증
    member_service_url: str = Field(default="http://localhost:8081") # member service 호출할 내부 주소
    ai_notification_internal_key: str = Field(default="", repr=False)
    ai_authz_key: str = Field(repr=False)       # member service가 AI Service를 식별하기 위한 내부 인증 키

    # WorkOrder resource recheck (optional until Tool activation)
    workorder_service_url: str = Field(default="http://localhost:8083")
    ai_workorder_read_key: str = Field(default="", repr=False)
    workorder_auth_timeout_seconds: float = Field(default=5.0, gt=0, le=30)

    # JWT
    # Member Service가 발급한 JWT의 RSA 서명 검증
    jwt_public_key_path: str = Field(default="local-secrets/jwt/public_key.pem")
    # 허용할 JWT 발급자
    jwt_issuer: str = Field(default="fixops-auth")
    # AI Service가 수신할 수 있는 토큰인지 검증
    jwt_audience: str = Field(default="fixops-api")

    embedding_model: str
    embedding_dimensions: int = Field(default=1536, gt=0, le=2000)

    db_pool_min_size: int = Field(default=1, ge=1)
    db_pool_max_size: int = Field(default=8, ge=1)
    db_pool_timeout_seconds: float = Field(default=5.0, gt=0, le=30)

    # Agent에 전달한 이전 대화 이력 토큰 예산
    agent_history_token_budget: int = Field(default=6000, ge=1000, le=30000)

    # 외부 AI 제공자 호출
    llm_timeout_seconds: float = Field(default=60.0, gt=0, le=120)
    llm_max_retries: int = Field(default=1, ge=0, le=3)

    embedding_timeout_seconds: float = Field(default=30.0, gt=0, le=60)
    embedding_max_retries: int = Field(default=1, ge=0, le=3)

    # Member Service 권한 검증
    member_auth_timeout_seconds: float = Field(default=5.0, gt=0, le=30)
    member_auth_max_retries: int = Field(default=1, ge=0, le=2)

    # env_file : 읽어 올 .env 파일 경로
    # env_file_encoding : 파일의 문자 인코딩
    # extra : 정의하지 않은 추가 환경변수를 어떻게 처리할지 지정
    # extra="ignore" : .env 파일에 클래스에서 정의하지 않은 항목이 있더라도 무시하도록 하는 설정
    model_config = SettingsConfigDict(
        # 설정 파일 경로
        env_file=ENV_FILE,
        # 파일 인코딩 방식
        env_file_encoding="utf-8",
        # 모델에 정의되지 않은 추가 항목 무시
        extra="ignore",
    )


# @lru_cache : 함수의 실행 결과를 캐싱하는 데코레이터
# 한 번 생성한 설정 객체를 다음 호출에서 다시 사용할 수 있도록 해주는 기능
@lru_cache
def get_settings() -> Settings:
    return Settings()


@lru_cache
def get_database_settings() -> DatabaseSettings:
    return DatabaseSettings()


@lru_cache
def get_telemetry_settings() -> TelemetrySettings:
    return TelemetrySettings()
