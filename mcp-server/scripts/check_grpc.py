
import argparse
import asyncio
import json

from getpass import getpass
from uuid import uuid4

import grpc

from app.clients.schedule_grpc_client import ScheduleGrpcClient
from app.core.config import get_settings
from app.services.schedule_grpc_executor import execute_grpc_tool

from fixops.schedule.v1 import schedule_pb2_grpc


def parse_args() -> argparse.Namespace:

    parser = argparse.ArgumentParser(
        description="FixOps Java WorkOrder gRPC 연동 테스트",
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
        default=None,
    )

    return parser.parse_args()


async def main() -> int:

    args = parse_args()
    settings = get_settings()

    target = settings.workorder_grpc_target
    service_key = settings.workorder_grpc_service_key
    timeout = settings.workorder_grpc_timeout_seconds

    # 평문 gRPC 테스트는 로컬 환경으로 제한
    if target.split(":")[0] not in (
        "127.0.0.1",
        "localhost",
    ):
        print("로컬 gRPC 주소를 사용하세요.")
        return 1

    # 실제 서비스 키 길이 확인
    if len(service_key.encode("utf-8")) < 43:
        print("WorkOrder gRPC 서비스 키 설정을 확인하세요.")
        return 1

    print("========================================")
    print("FixOps WorkOrder gRPC 연동 테스트")
    print("========================================")
    print(f"Target          : {target}")
    print(f"WorkOrder ID    : {args.work_order_id}")
    print(f"Date            : {args.date}")
    print(f"Organization ID : {args.organization_id}")
    print(f"Complex ID      : {args.complex_id}")
    print(f"Timeout         : {timeout}s")
    print("========================================")

    # 실제 JWT 입력
    token = getpass("Access Token: ").strip()

    if not token:
        print("Access Token이 필요합니다.")
        return 1

    bearer = (
        token
        if token.startswith("Bearer ")
        else f"Bearer {token}"
    )

    trace_id = str(uuid4())

    # Java gRPC Server 연결
    async with grpc.aio.insecure_channel(target) as channel:

        stub = schedule_pb2_grpc.ScheduleQueryServiceStub(
            channel,
        )

        grpc_client = ScheduleGrpcClient(
            stub,
            service_key=service_key,
            timeout=timeout,
        )

        # 기존 gRPC Executor 실행
        result = await execute_grpc_tool(
            grpc_client=grpc_client,
            work_order_id=args.work_order_id,
            target_date=args.date,
            bearer=bearer,
            organization_id=args.organization_id,
            complex_id=args.complex_id,
            trace_id=trace_id,
        )

    # FixOps 표준 응답 출력
    print("\n[gRPC Result]")

    print(
        json.dumps(
            result.model_dump(
                mode="json",
                by_alias=True,
            ),
            ensure_ascii=False,
            indent=4,
        )
    )

    return 0 if result.ok else 1


if __name__ == "__main__":
    raise SystemExit(asyncio.run(main()))
