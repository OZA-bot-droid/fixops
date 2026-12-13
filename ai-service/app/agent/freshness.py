"""최신 업무 데이터 조회가 필요한 질문을 판별하고 필수 Tool의 실행 여부를 검증"""
import json

from app.agent.request_scope import RequestDecision
from app.integrations.asset_response import ALLOWED_ASSET_TOOLS
from app.integrations.booking_response import ALLOWED_BOOKING_TOOLS
from app.integrations.inventory_response import ALLOWED_INVENTORY_TOOLS
from app.integrations.workorder_response import ALLOWED_WORKORDER_TOOLS

# | : 두 집합의 합집합을 만드는 연산자
MCP_TOOLS = (
    ALLOWED_INVENTORY_TOOLS | ALLOWED_ASSET_TOOLS
    | ALLOWED_WORKORDER_TOOLS | ALLOWED_BOOKING_TOOLS
)

EVIDENCE_TOOL_GROUPS = {
    "INVENTORY_QUANTITY": frozenset({
        "search_parts",
        "get_part_stock",
    }),

    "INVENTORY_DETAIL": frozenset({
        "get_part_stock",
    }),

    "INVENTORY_LOW_STOCK": frozenset({
        "get_low_stock_parts",
    }),

    "ASSET_SEARCH": frozenset({
        "search_assets",
    }),

    "ASSET_DETAIL": frozenset({
        "get_asset_info",
    }),

    "WORKORDER_SEARCH": frozenset({"search_work_orders"}),
    "WORKORDER_MY_SEARCH": frozenset({"get_my_work_orders"}),
    "WORKORDER_DETAIL": frozenset({"get_work_order"}),
    "BOOKING_AVAILABILITY": frozenset({"get_available_slots"}),

    "DOCUMENT_LIST": frozenset({
        "list_facility_documents",
    }),

    "DOCUMENT_SEARCH": frozenset({
        "search_facility_manuals",
    }),

    "DOCUMENT_SUMMARY": frozenset({
        "summarize_facility_documents",
    }),
}

def required_tool_groups(
    decision: RequestDecision,
) -> list[frozenset[str]]:
    """분류된 조회 근거를 검증 가능한 Tool Group으로 변환"""

    return [
        EVIDENCE_TOOL_GROUPS[evidence]
        for evidence in decision.required_evidence
    ]


def successful_tools(messages) -> set[str]:
    """Tool Message의 상태와 응답 형식을 검증하여 정상 실행된 Tool의 이름을 반환"""
    names = set()

    for item in messages:
        # Tool Message가 아니거나 실행에 실패한 메시지는 제외한다.
        if getattr(item, "type", None) != "tool" or getattr(item, "status", None) == "error":
            continue

        name = getattr(item, "name", None)
        content = getattr(item, "content", None)

        # MCP Tool의 JSON 응답이 정상적인 성공 형식인지 검증
        if name in MCP_TOOLS:
            try:
                payload = json.loads(content)
            except (TypeError, ValueError):
                continue

            if (
                isinstance(payload, dict)
                and payload.get("ok") is True
                and payload.get("toolName") == name
            ):
                names.add(name)

        elif name == "search_facility_manuals" and isinstance(content, str):
            if content.startswith("다음은 검색된 PDF의 참고 자료입니다.") or content == "접근 가능한 문서에서 관련 내용을 확인하지 못했습니다.":
                names.add(name)

        elif name == "list_facility_documents" and isinstance(content, str):
            if content == "현재 접근 가능한 등록 PDF 문서가 없습니다.":
                names.add(name)
            else:
                try:
                    payload = json.loads(content)
                except (TypeError, ValueError):
                    continue

                if isinstance(payload, dict) and isinstance(payload.get("documents"), list):
                    names.add(name)

    return names
