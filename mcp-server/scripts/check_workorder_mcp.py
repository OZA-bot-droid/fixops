"""실제 WorkOrder MCP Tool 연동 테스트."""

import argparse
import asyncio
import json

from getpass import getpass

import httpx

from mcp.client.session import ClientSession
from mcp.client.streamable_http import (
    streamable_http_client,
)

from app.core.config import get_settings


MCP_URL = "http://127.0.0.1:8090/mcp"


def parse_args():

    parser = argparse.ArgumentParser(
        description="FixOps WorkOrder MCP Tool 테스트",
    )

    parser.add_argument(
        "--query",
        default="",
    )

    parser.add_argument(
        "--organization-id",
        type=int,
        required=True,
    )

    parser.add_argument(
        "--complex-id",
        type=int,
        default=None,
    )

    parser.add_argument(
        "--page",
        type=int,
        default=0,
    )

    parser.add_argument(
        "--size",
        type=int,
        default=10,
    )

    return parser.parse_args()


async def main() -> int:

    args = parse_args()

    settings = get_settings()

    if len(
        settings.mcp_service_key.encode("utf-8")
    ) < 43:

        print("MCP_SERVICE_KEY 설정을 확인하세요.")

        return 1

    token = getpass(
        "Access Token: ",
    ).strip()

    if token.startswith("Bearer "):

        bearer = token

    else:

        bearer = f"Bearer {token}"

    if not token:

        print("Access Token이 필요합니다.")

        return 1

    headers = {
        "Authorization": bearer,
        "X-FixOps-MCP-Key": (
            settings.mcp_service_key
        ),
        "X-Organization-Id": (
            str(args.organization_id)
        ),
    }

    if args.complex_id is not None:

        headers["X-Complex-Id"] = (
            str(args.complex_id)
        )

    arguments = {
        "query": args.query,
        "page": args.page,
        "size": args.size,
    }

    async with httpx.AsyncClient(
        headers=headers,
        timeout=15.0,
    ) as http_client:

        async with streamable_http_client(
            MCP_URL,
            http_client=http_client,
        ) as (read_stream, write_stream):

            async with ClientSession(
                read_stream,
                write_stream,
            ) as session:

                await session.initialize()

                tools = await session.list_tools()

                print("\n[MCP Tool List]")

                for tool in tools.tools:

                    print(f"- {tool.name}")

                target_tool = next(
                    (
                        tool
                        for tool in tools.tools
                        if tool.name
                        == "search_work_orders"
                    ),
                    None,
                )

                if target_tool is None:

                    print(
                        "search_work_orders가 "
                        "등록되지 않았습니다."
                    )

                    return 1

                print("\n[WorkOrder Tool Schema]")

                print(
                    json.dumps(
                        target_tool.input_schema,
                        ensure_ascii=False,
                        indent=4,
                    )
                )

                result = await session.call_tool(
                    "search_work_orders",
                    arguments=arguments,
                )

                print("\n[MCP Result]")

                payload = result.structured_content

                if payload is None:

                    print(
                        result.model_dump_json(
                            by_alias=True,
                            indent=4,
                        )
                    )

                    return 1

                print(
                    json.dumps(
                        payload,
                        ensure_ascii=False,
                        indent=4,
                    )
                )

                if (
                    result.is_error
                    or payload.get("ok") is not True
                ):

                    return 1

    return 0


if __name__ == "__main__":

    raise SystemExit(
        asyncio.run(main()),
    )