
# 실제 MCP 호출용 테스트 스크립트


"""로컬 Booking MCP Tool 실제 호출 테스트."""

import argparse
import asyncio
import json

from getpass import getpass

from mcp import ClientSession
from mcp.client.streamable_http import streamable_http_client

from app.core.config import get_settings


async def main() -> int:

    parser = argparse.ArgumentParser(
        description="FixOps Booking MCP 연동 테스트",
    )

    parser.add_argument(
        "--work-order-id",
        type=int,
        required=True,
    )

    parser.add_argument(
        "--date",
        required=True,
    )

    parser.add_argument(
        "--organization-id",
        type=int,
        required=True,
    )

    parser.add_argument(
        "--complex-id",
        type=int,
    )

    args = parser.parse_args()

    settings = get_settings()

    if len(settings.mcp_service_key.encode("utf-8")) < 43:
        print("MCP_SERVICE_KEY 설정을 확인하세요.")
        return 1

    token = getpass("Access Token: ").strip()

    bearer = (
        token
        if token.startswith("Bearer ")
        else f"Bearer {token}"
    )

    headers = {
        "x-fixops-mcp-key": settings.mcp_service_key,
        "authorization": bearer,
        "x-organization-id": str(args.organization_id),
    }

    if args.complex_id is not None:

        headers["x-complex-id"] = str(
            args.complex_id,
        )

    import httpx

    async with httpx.AsyncClient(
        headers=headers,
        timeout=10.0,
        follow_redirects=False,
    ) as http_client:

        async with streamable_http_client(
            "http://127.0.0.1:8090/mcp",
            http_client=http_client,
        ) as (read_stream, write_stream, ):

            async with ClientSession(
                read_stream,
                write_stream,
            ) as session:

                await session.initialize()

                # 1. 등록된 Tool 목록 확인
                tools = await session.list_tools()

                print("\n[MCP Tool List]")

                for tool in tools.tools:
                    print(f"- {tool.name}")

                booking_tool = next(
                    (
                        tool
                        for tool in tools.tools
                        if tool.name == "get_available_slots"
                    ),
                    None,
                )

                if booking_tool is None:
                    print("Booking Tool이 등록되지 않았습니다.")
                    return 1

                # 2. Tool 입력 스키마 확인
                print("\n[Booking Tool Schema]")

                print(
                    json.dumps(
                        booking_tool.input_schema,
                        ensure_ascii=False,
                        indent=4,
                    ),
                )

                # 3. 실제 Booking Tool 호출
                result = await session.call_tool(
                    "get_available_slots",
                    arguments={
                        "workOrderId": args.work_order_id,
                        "date": args.date,
                    },
                )

                # 4. 결과 출력
                payload = result.structured_content

                print("\n[MCP Result]")

                print(
                    json.dumps(
                        result.model_dump(
                            mode="json",
                            by_alias=True,
                            exclude_none=True,
                        ),
                        ensure_ascii=False,
                        indent=4,
                    ),
                )

                return (
                    0
                    if (
                        not result.is_error
                        and isinstance(payload, dict)
                        and payload.get("ok") is True
                    )
                    else 1
                )


if __name__ == "__main__":
    raise SystemExit(asyncio.run(main()))
