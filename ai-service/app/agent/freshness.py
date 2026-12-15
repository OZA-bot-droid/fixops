"""최신 업무 데이터 조회가 필요한 질문을 판별하고 필수 Tool의 실행 여부를 검증"""
import json
import logging

from langchain.agents.middleware import AgentMiddleware, ModelResponse
from langchain_core.messages import SystemMessage

from app.agent.request_scope import RequestDecision
from app.integrations.inventory_response import ALLOWED_INVENTORY_TOOLS
from app.integrations.asset_response import ALLOWED_ASSET_TOOLS
from app.integrations.workorder_response import ALLOWED_WORKORDER_TOOLS
from app.integrations.booking_response import ALLOWED_BOOKING_TOOLS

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


logger = logging.getLogger(__name__)


def missing_tool_groups(required, messages):
    """현재 요청에서 성공한 근거만 필수 그룹 충족으로 인정한다."""
    completed = successful_tools(messages)

    return [group for group in required if not group & completed]


def _with_evidence_instruction(request, missing, *, retry=False):
    """현재 모델 호출에만 누락된 근거를 전달한다."""

    groups = "; ".join(", ".join(sorted(group)) for group in missing)
    instruction = (
        "\n[서버 조회 근거 검증] 아직 성공하지 않은 필수 조회 그룹: " + groups + ". "
        "현재 요청과 이번 Tool 결과를 검토하여 필요한 조회를 계속하세요. "
        "이미 성공한 조회를 불필요하게 반복하지 마세요. "
        "필수 인자나 대상이 불명확하거나 조회 권한이 없으면 추측하거나 우회하지 마세요."
    )

    if retry:
        instruction += " 이전 모델 응답이 필수 조회를 완료하기 전에 종료되었습니다. 필요한 다음 행동을 다시 판단하세요."

    original = request.system_message
    content = original.content if original is not None else ""

    if isinstance(content, str):
        content += instruction
    else:
        content = [*content, {"type": "text", "text": instruction}]

    system = (
        original.model_copy(update={"content": content})
        if original is not None else SystemMessage(content=content)
    )

    return request.override(system_message=system)


def build_freshness_middleware(required, execution):
    """기존 Agent 루프에서 누락된 조회 근거를 알려주고 최대 한 번 재판단한다."""
    required = tuple(required)

    class FreshnessMiddleware(AgentMiddleware):
        def __init__(self):
            super().__init__()
            self.retried = False

        async def awrap_model_call(self, request, handler):

            missing = missing_tool_groups(required, request.messages)
            if not missing or not request.tools:
                return await handler(request)

            # 오류를 받은 Tool을 재시도하거나 다른 경로로 우회하지 않는다.
            if any(
                getattr(item, "type", None) == "tool"
                and getattr(item, "status", None) == "error"
                for item in request.messages
            ):
                return await handler(request)

            response = await handler(_with_evidence_instruction(request, missing))
            if (
                self.retried
                or not isinstance(response, ModelResponse)
                or not response.result
                or any(
                    getattr(item, "tool_calls", None)
                    or getattr(item, "invalid_tool_calls", None)
                    for item in response.result
                )
                or not execution.can_retry_with_tool()
            ):
                return response

            # 조회가 시작된 복합 요청은 필요한 근거 그룹의 Tool만 재판단 후보로 제공한다.
            # 단일 그룹 또는 첫 조회에서는 선행 검색이 필요할 수 있으므로 기존 목록을 유지한다.
            candidates = request.tools
            if 0 < len(missing) < len(required):

                names = set().union(*required)
                shortlist = [tool for tool in candidates if getattr(tool, "name", None) in names]

                if shortlist and all(
                    group & {tool.name for tool in shortlist} for group in missing
                ):
                    candidates = shortlist

            self.retried = True
            logger.info("[AI AGENT] Reconsider incomplete evidence: %s", [sorted(group) for group in missing])
            retry_request = _with_evidence_instruction(request, missing, retry=True)

            # auto를 유지하여 추가 질문이 필요한 상황에서 잘못된 Tool 인자를 강제하지 않는다.
            return await handler(retry_request.override(tools=candidates, tool_choice="auto"))

    return FreshnessMiddleware()
