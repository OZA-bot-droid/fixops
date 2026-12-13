"""MCP Server의 초기화, Tool 등록 및 Streamable HTTP 실행을 담당한다.

Service Authentication, Delegated User Identity 및
각 업무 서비스의 독립적인 권한 검증을 기반으로
읽기 전용 Tool을 제공한다.
"""
import os
from contextlib import asynccontextmanager

from mcp.server.mcpserver import MCPServer
from mcp.server.transport_security import TransportSecuritySettings

from app.core.safe_logging import configure_safe_logging
from app.core.telemetry import configure_telemetry
from app.clients.http_client import inventory_client_lifespan
from app.tools.dev import register_dev_tools
from app.tools.inventory import register as register_inventory_tools
from app.tools.asset import register as register_asset_tools

from app.tools.workorder import register as register_workorder_tools
from app.tools.workorder_read import register as register_workorder_read_tools
from app.tools.booking_confirmed import register as register_confirmed_booking_tools
from app.tools.booking import register as register_booking_tools

@asynccontextmanager
async def lifespan(server):
    """MCP Server의 Lifecycle에 맞춰 Inventory HTTP Client를 생성하고 정리"""

    # Inventory HTTP Client를 생성하고 Lifespan Context를 통해 공유
    async with inventory_client_lifespan() as client:
        yield {"inventory_client": client}


# MCP Server 객체 생성 및 Lifecycle 설정
mcp = MCPServer("FixOps MCP Server", lifespan=lifespan)

# 개발 및 연결 검증에 사용하는 Tool 등록
register_dev_tools(mcp)

# Inventory Service 조회에 사용하는 Tool 등록
register_inventory_tools(mcp)

# Asset Service 조회 Tool 등록
register_asset_tools(mcp)

# WorkOrder Service REST 조회 Tool
register_workorder_tools(mcp)
register_workorder_read_tools(mcp)
register_confirmed_booking_tools(mcp)

# Booking Service gRPC 조회 Tool
register_booking_tools(mcp)

def main() -> None:
    """로그 보호 및 OpenTelemetry를 초기화하고 MCP Server를 실행"""

    # Compose/Docker Network 수준에서도 접근 범위를 제한해야 한다.
    # Host Header 및 DNS Rebinding 보호 설정은 현재 사용 중인 MCP SDK 버전을 기준으로 검증해야 한다.
    configure_safe_logging()
    provider = configure_telemetry()

    try:
        mcp.run(
            transport="streamable-http",
            host=os.getenv("MCP_BIND_HOST", "0.0.0.0"),
            port=int(os.getenv("MCP_PORT", "8090")),
            stateless_http=True,
            json_response=True,
            transport_security=TransportSecuritySettings(
                enable_dns_rebinding_protection=True,
                allowed_hosts=["mcp", "mcp:*", "localhost", "localhost:*", "127.0.0.1:*"],
                allowed_origins=[],
            ),
        )

    finally:
        # MCP Server 종료 시 OpenTelemetry 관련 자원을 정리
        if provider is not None:
            provider.shutdown()

if __name__ == "__main__":
    main()
