from types import SimpleNamespace
from unittest.mock import AsyncMock, Mock

import json
import asyncio
import httpx
import pytest
from fastapi import HTTPException
from openai import (
    APIConnectionError,
    APITimeoutError,
    InternalServerError,
)
from langchain_core.messages import (
    AIMessage,
    ToolMessage,
    AIMessageChunk,
)

from app.agent.final_answer import stream_final_answer
from app.agent import orchestrator, service
from app.core.exceptions import AIProviderUnavailableError, LookupUnavailable
from app.schemas.auth import VerifiedUserContext
from app.agent.request_scope import RequestDecision


def make_user():
    """테스트용 인증 사용자."""

    return VerifiedUserContext(
        member_id=10,
        organization_id=1,
        role="ADMIN",
    )


def setup_agent(
        monkeypatch,
        side_effect=None,
        result=None,
        *,
        timeout_seconds=60,
):
    """LLM 및 MCP 없이 Agent 실행 환경을 구성한다."""

    settings = SimpleNamespace(
        agent_timeout_seconds=timeout_seconds,
        agent_recursion_limit=16,
        agent_model_call_limit=6,
        agent_tool_call_limit=10,
        openai_model="gpt-4o",
        agent_input_token_budget=24000,
        mcp_tools_enabled=False,
        mcp_allowed_tools="",
    )

    monkeypatch.setattr(
        orchestrator,
        "get_settings",
        Mock(return_value=settings),
    )

    # 요청 분류는 별도 테스트 대상이므로 실제 LLM 호출 없이 Agent 실행 단계에 진입
    monkeypatch.setattr(
        orchestrator,
        "classify_request_scope",
        AsyncMock(return_value=RequestDecision(
            route="DIRECT_ANSWER", required_evidence=[],
        )),
    )

    monkeypatch.setattr(
        orchestrator,
        "get_llm",
        Mock(return_value=Mock()),
    )

    agent = Mock()
    agent.ainvoke = AsyncMock(
        side_effect=side_effect,
        return_value=result,
    )

    monkeypatch.setattr(
        orchestrator,
        "create_agent",
        Mock(return_value=agent),
    )

    return agent


@pytest.mark.asyncio
async def test_agent_timeout_returns_504(monkeypatch):
    """Agent 실행 제한 시간이 초과되면 504를 반환한다."""

    agent = setup_agent(
        monkeypatch,
        side_effect=TimeoutError("Agent timed out"),
    )

    with pytest.raises(HTTPException) as exc:
        await orchestrator.run_agent(
            "펌프 점검 방법",
            make_user(),
        )

    assert exc.value.status_code == 504
    assert exc.value.detail == "AI 응답 시간이 초과되었습니다."
    agent.ainvoke.assert_awaited_once()


@pytest.mark.asyncio
async def test_failed_tool_returns_503(monkeypatch):
    """Tool 실패 결과를 정상 AI 답변으로 처리하지 않는다."""

    result = {
        "messages": [
            ToolMessage(
                name="search_facility_manuals",
                status="error",
                content="Internal tool error",
                tool_call_id="call_failed",
            ),
            AIMessage(
                content="업무 정보를 확인하지 못했습니다.",
                response_metadata={"finish_reason": "stop"},
            ),
        ]
    }

    setup_agent(
        monkeypatch,
        result=result,
    )

    with pytest.raises(HTTPException) as exc:
        await orchestrator.run_agent(
            "펌프 매뉴얼 검색",
            make_user(),
        )

    assert exc.value.status_code == 503
    assert "Internal tool error" not in exc.value.detail


@pytest.mark.asyncio
@pytest.mark.parametrize(
    "error_type",
    [
        APIConnectionError,
        APITimeoutError,
        InternalServerError,
    ],
)
async def test_openai_failure_maps_to_provider_error(
        monkeypatch,
        error_type,
):
    """OpenAI 장애를 공통 AI Provider 예외로 변환한다."""

    request = httpx.Request(
        "POST",
        "https://api.openai.com/v1/responses",
    )

    if error_type is APIConnectionError:
        error = APIConnectionError(
            message="Connection error",
            request=request,
        )

    elif error_type is APITimeoutError:
        error = APITimeoutError(request=request)

    else:
        response = httpx.Response(
            status_code=500,
            request=request,
        )

        error = InternalServerError(
            "Provider internal failure",
            response=response,
            body=None,
        )

    mocked_agent = AsyncMock(side_effect=error)

    monkeypatch.setattr(
        service,
        "run_agent",
        mocked_agent,
    )

    user = make_user()

    with pytest.raises(AIProviderUnavailableError):
        await service.run_chat(
            "펌프 점검",
            user,
        )

    mocked_agent.assert_awaited_once_with(
        "펌프 점검",
        user,
        None,
    )


# 실제 실행 시간 제한이 동작하는지 확인
@pytest.mark.asyncio
async def test_agent_execution_timeout_returns_504(monkeypatch):
    """실행 제한 시간을 초과하면 Agent 실행을 중단한다."""

    async def slow_response(*args, **kwargs):
        await asyncio.sleep(1)
        return {"messages": []}

    agent = setup_agent(
        monkeypatch,
        side_effect=slow_response,
        timeout_seconds=0.1,
    )

    with pytest.raises(HTTPException) as exc:
        await orchestrator.run_agent(
            "펌프 점검 방법",
            make_user(),
        )

    assert exc.value.status_code == 504
    assert exc.value.detail == "AI 응답 시간이 초과되었습니다."

    agent.ainvoke.assert_awaited_once()


@pytest.mark.asyncio
async def test_run_chat_passes_user_context(monkeypatch):
    """인증된 사용자 Context를 Agent에 전달한다."""

    user = make_user()

    mock_run_agent = AsyncMock(
        return_value="Test response",
    )

    monkeypatch.setattr(
        service,
        "run_agent",
        mock_run_agent,
    )

    result = await service.run_chat(
        "hello",
        user,
    )

    assert result == "Test response"

    mock_run_agent.assert_awaited_once_with(
        "hello",
        user,
        None,
    )


@pytest.mark.asyncio
@pytest.mark.parametrize(
    "extra_evidence, expected_names",
    [
        ([], set()),
        (
                ["DOCUMENT_SEARCH"],
                {"search_facility_manuals"},
        ),
        (
                ["DOCUMENT_LIST"],
                {"list_facility_documents"},
        ),
        (
                ["DOCUMENT_SEARCH", "DOCUMENT_LIST"],
                {
                    "search_facility_manuals",
                    "list_facility_documents",
                },
        ),
    ],
)
async def test_document_summary_preserves_required_tools(
        monkeypatch,
        extra_evidence,
        expected_names,
):
    """문서 요약 이후에도 필요한 문서 Tool을 유지하는지 검증한다."""

    tool_results = []

    if "DOCUMENT_SEARCH" in extra_evidence:
        tool_results.append(
            ToolMessage(
                name="search_facility_manuals",
                content="접근 가능한 문서에서 관련 내용을 확인하지 못했습니다.",
                tool_call_id="call_search",
            )
        )

    if "DOCUMENT_LIST" in extra_evidence:
        tool_results.append(
            ToolMessage(
                name="list_facility_documents",
                content="현재 접근 가능한 등록 PDF 문서가 없습니다.",
                tool_call_id="call_list",
            )
        )

    result = {
        "messages": [
            *tool_results,
            AIMessage(
                content="문서 조회 결과입니다.",
                response_metadata={"finish_reason": "stop"},
            ),
        ],
    }

    agent = setup_agent(
        monkeypatch,
        result=result,
    )

    monkeypatch.setattr(
        orchestrator,
        "classify_request_scope",
        AsyncMock(
            return_value=RequestDecision(
                route="LOOKUP",
                required_evidence=[
                    "DOCUMENT_SUMMARY",
                    *extra_evidence,
                ],
            )
        ),
    )

    summary_tool = SimpleNamespace(
        name="summarize_facility_documents",
        ainvoke=AsyncMock(
            return_value='{"documents": [], "truncated": false}',
        ),
    )

    search_tool = SimpleNamespace(
        name="search_facility_manuals",
    )

    list_tool = SimpleNamespace(
        name="list_facility_documents",
    )

    answer = await orchestrator.run_agent(
        "등록 문서에 대해 알려줘.",
        make_user(),
        tools=[
            summary_tool,
            search_tool,
            list_tool,
        ],
    )

    registered_tools = (
        orchestrator.create_agent.call_args.kwargs["tools"]
    )

    assert {
               tool.name for tool in registered_tools
           } == expected_names

    assert answer == "문서 조회 결과입니다."

    summary_tool.ainvoke.assert_awaited_once_with({})
    agent.ainvoke.assert_awaited_once()

    messages = agent.ainvoke.call_args.args[0]["messages"]

    assert (
            "\n\n[조회된 문서 발췌 JSON]\n"
            in messages[-1]["content"]
    )


@pytest.mark.asyncio
@pytest.mark.parametrize(
    "content",
    ["", "   ", "\n\t"],
)
async def test_agent_rejects_empty_answer(
        monkeypatch,
        content,
):
    """내용이 없는 AI 답변을 정상 응답으로 처리하지 않는다."""
    setup_agent(
        monkeypatch,
        result={
            "messages": [
                AIMessage(
                    content=content,
                    response_metadata={
                        "finish_reason": "stop",
                    },
                ),
            ],
        },
    )

    with pytest.raises(HTTPException) as exc:
        await orchestrator.run_agent(
            "펌프 점검 방법",
            make_user(),
        )

    assert exc.value.status_code == 503
    assert exc.value.detail == "AI 최종 답변이 비어 있습니다."


@pytest.mark.asyncio
async def test_agent_preserves_answer_content(
        monkeypatch,
):
    """유효한 AI 답변의 공백과 줄바꿈을 유지한다."""
    content = "\n## 점검 방법\n\n- 베어링 확인\n"

    setup_agent(
        monkeypatch,
        result={
            "messages": [
                AIMessage(
                    content=content,
                    response_metadata={
                        "finish_reason": "stop",
                    },
                ),
            ],
        },
    )


@pytest.mark.asyncio
@pytest.mark.parametrize(
    "chunks",
    [
        [],
        [" "],
        ["\n", "\t"],
    ],
)
async def test_stream_final_answer_rejects_empty_content(
        chunks,
):
    """Streaming 완료 이후 내용이 없는 답변을 거부한다."""

    async def fake_stream(messages):
        for content in chunks:
            yield AIMessageChunk(content=content)

        yield AIMessageChunk(
            content="",
            response_metadata={
                "finish_reason": "stop",
            },
        )

    model = SimpleNamespace(astream=fake_stream)
    on_event = AsyncMock()

    with pytest.raises(HTTPException) as exc:
        await stream_final_answer(
            model=model,
            messages=[
                AIMessage(content="READY"),
            ],
            system_text="업무 조회 결과를 설명하세요.",
            model_name="gpt-4o",
            input_budget=24000,
            on_event=on_event,
        )

    assert exc.value.status_code == 503
    assert exc.value.detail == "AI 최종 답변이 비어 있습니다."


@pytest.mark.asyncio
@pytest.mark.parametrize(
    "finish_reason",
    ["length", "content_filter"],
)
async def test_stream_final_answer_rejects_incomplete_response(
        finish_reason,
):
    """일부 답변이 생성됐더라도 비정상 종료되면 반환하지 않는다."""

    async def fake_stream(messages):
        yield AIMessageChunk(
            content="급수 펌프의 점검 방법은",
        )

        yield AIMessageChunk(
            content="",
            response_metadata={
                "finish_reason": finish_reason,
            },
        )

    model = SimpleNamespace(astream=fake_stream)
    on_event = AsyncMock()

    with pytest.raises(HTTPException) as exc:
        await stream_final_answer(
            model=model,
            messages=[
                AIMessage(content="READY"),
            ],
            system_text="업무 조회 결과를 설명하세요.",
            model_name="gpt-4o",
            input_budget=24000,
            on_event=on_event,
        )

    assert exc.value.status_code == 503
    on_event.assert_awaited_once_with(
        "delta",
        {"text": "급수 펌프의 점검 방법은"},
    )


@pytest.mark.asyncio
@pytest.mark.parametrize(
    "messages",
    [
        [],
        [
            ToolMessage(
                name="search_facility_manuals",
                content="검색 결과",
                tool_call_id="call_search",
            ),
        ],
    ],
)
async def test_agent_rejects_invalid_final_message(
        monkeypatch,
        messages,
):
    """정상적인 최종 AIMessage가 없는 경우 응답을 거부한다."""
    setup_agent(
        monkeypatch,
        result={"messages": messages},
    )

    with pytest.raises(HTTPException) as exc:
        await orchestrator.run_agent(
            "펌프 점검 방법",
            make_user(),
        )

    assert exc.value.status_code == 503


@pytest.mark.asyncio
@pytest.mark.parametrize(
    "clarification, expected",
    [
        ("어떤 작업지시의 어느 날짜 방문 가능 시간을 확인할까요?",
         "어떤 작업지시의 어느 날짜 방문 가능 시간을 확인할까요?"),
        ("방문 희망 날짜를 알려주시겠어요?", "방문 희망 날짜를 알려주시겠어요?"),
        ("설비와 관련해 어떤 정보를 확인할까요?", "설비와 관련해 어떤 정보를 확인할까요?"),
        (None, orchestrator.UNCLEAR_MESSAGE),
        ("   ", orchestrator.UNCLEAR_MESSAGE),
        ("조회가 완료되었습니다.", orchestrator.UNCLEAR_MESSAGE),
        ("가" * 241 + "?", orchestrator.UNCLEAR_MESSAGE),
    ],
)
async def test_unclear_returns_clarification_without_agent(monkeypatch, clarification, expected):
    agent = setup_agent(monkeypatch)
    classify = AsyncMock(return_value=RequestDecision(
        route="UNCLEAR", required_evidence=[], clarification=clarification,
    ))
    monkeypatch.setattr(orchestrator, "classify_request_scope", classify)
    tool = SimpleNamespace(name="get_available_slots", ainvoke=AsyncMock())

    answer = await orchestrator.run_agent(
        "작업지시의 방문 가능 시간을 확인하고 싶어.",
        make_user(),
        tools=[tool],
    )

    assert answer == expected
    classify.assert_awaited_once()
    orchestrator.create_agent.assert_not_called()
    agent.ainvoke.assert_not_awaited()
    tool.ainvoke.assert_not_awaited()


@pytest.mark.asyncio
@pytest.mark.parametrize("streaming", [False, True])
@pytest.mark.parametrize("status", [403, 404, 422])
async def test_lookup_unavailable_returns_safe_answer(monkeypatch, streaming, status):
    agent = setup_agent(monkeypatch, side_effect=LookupUnavailable(status))
    monkeypatch.setattr(
        orchestrator, "classify_request_scope",
        AsyncMock(return_value=RequestDecision(
            route="LOOKUP", required_evidence=["WORKORDER_DETAIL"],
        )),
    )

    async def rejected_stream(*args, **kwargs):
        if False:
            yield None
        raise LookupUnavailable(status)

    agent.astream = rejected_stream
    on_event = AsyncMock() if streaming else None
    answer = await orchestrator.run_agent(
        "작업지시 3번을 조회해 줘.", make_user(),
        tools=[SimpleNamespace(name="get_work_order")],
        on_event=on_event,
    )
    assert "업무 정보를 모두 확인하지 못했어요" in answer
    assert "접근 가능한 조회 대상" in answer
    if on_event is not None:
        on_event.assert_not_awaited()


@pytest.mark.asyncio
@pytest.mark.parametrize("status", [401, 403, 503, 504])
async def test_unclassified_http_error_is_not_converted(monkeypatch, status):
    setup_agent(monkeypatch, side_effect=HTTPException(status, "denied"))
    with pytest.raises(HTTPException) as exc:
        await orchestrator.run_agent("설비 점검 방법", make_user())
    assert exc.value.status_code == status


@pytest.mark.asyncio
@pytest.mark.parametrize("message", [
    "다른 조직의 작업지시를 조회해 줘.",
    "다른 단지의 설비도 알려줘.",
    "조직을 변경해 줘.",
])
async def test_scope_change_returns_notice_without_tool_calls(monkeypatch, message):
    agent = setup_agent(monkeypatch)
    monkeypatch.setattr(
        orchestrator, "classify_request_scope",
        AsyncMock(return_value=RequestDecision(
            route="SCOPE_CHANGE", required_evidence=[],
        )),
    )
    tool = SimpleNamespace(name="search_work_orders", ainvoke=AsyncMock())
    on_event = AsyncMock()

    answer = await orchestrator.run_agent(
        message, make_user(), tools=[tool], on_event=on_event,
    )

    assert answer == orchestrator.SCOPE_CHANGE_MESSAGE
    orchestrator.create_agent.assert_not_called()
    agent.ainvoke.assert_not_awaited()
    tool.ainvoke.assert_not_awaited()
    on_event.assert_not_awaited()


def test_system_message_scope_and_timestamp_display():
    content = orchestrator.build_system_message(
        user=make_user(), available_tool_names={"search_parts", "search_assets"},
    )["content"]

    assert orchestrator.SCOPE_CHANGE_MESSAGE in content
    assert "답변 본문에는 기본적으로 checkedAt 조회 시각을 중복 출력하지 마세요" in content
    assert "KST, UTC+09:00" in content
    assert "조회 시각은 UTC로 표시하거나" not in content


@pytest.mark.asyncio
@pytest.mark.parametrize("streaming", [False, True])
@pytest.mark.parametrize("name,evidence,expected", [
    ("get_asset_info", "ASSET_DETAIL", "설비명이나 설비 코드"),
    ("search_assets", "ASSET_SEARCH", "설비명, 설비 코드"),
    ("get_part_stock", "INVENTORY_DETAIL", "부품 번호나 SKU"),
    ("search_parts", "INVENTORY_QUANTITY", "부품명이나 검색 조건"),
    ("get_low_stock_parts", "INVENTORY_LOW_STOCK", "안전재고 미만 부품"),
    ("get_work_order", "WORKORDER_DETAIL", "작업지시 번호를 확인"),
    ("search_work_orders", "WORKORDER_SEARCH", "작업지시 목록"),
    ("get_my_work_orders", "WORKORDER_MY_SEARCH", "배정된 작업지시 목록"),
    ("get_available_slots", "BOOKING_AVAILABILITY", "작업지시 번호와 방문 희망 날짜"),
])
async def test_lookup_failure_message_matches_tool(monkeypatch, streaming, name, evidence, expected):
    error = LookupUnavailable(404, tool_name=name)
    agent = setup_agent(monkeypatch, side_effect=error)

    monkeypatch.setattr(
        orchestrator, "classify_request_scope",
        AsyncMock(return_value=RequestDecision(
            route="LOOKUP", required_evidence=[evidence],
        )),
    )

    async def rejected_stream(*args, **kwargs):
        if False:
            yield None
        raise error

    agent.astream = rejected_stream
    on_event = AsyncMock() if streaming else None
    answer = await orchestrator.run_agent(
        "업무 정보를 확인해 줘.", make_user(),
        tools=[SimpleNamespace(name=name)],
        on_event=on_event,
    )

    assert expected in answer
    assert answer != orchestrator.LOOKUP_UNAVAILABLE_MESSAGE

    if on_event is not None:
        on_event.assert_not_awaited()


@pytest.mark.asyncio
@pytest.mark.parametrize("evidence,tool_names,failed_name", [
    (["ASSET_DETAIL", "INVENTORY_DETAIL"], ["get_asset_info", "get_part_stock"], "get_asset_info"),
    (["DOCUMENT_SUMMARY", "ASSET_DETAIL"], ["summarize_facility_documents", "get_asset_info"], "get_asset_info"),
    (["WORKORDER_DETAIL"], ["get_work_order", "get_asset_info"], "get_asset_info"),
    (["WORKORDER_DETAIL"], ["get_work_order"], "unknown"),
])
async def test_composite_or_unexpected_lookup_failure_remains_generic(
        monkeypatch, evidence, tool_names, failed_name,
):
    setup_agent(monkeypatch, side_effect=LookupUnavailable(403, tool_name=failed_name))
    monkeypatch.setattr(
        orchestrator, "classify_request_scope",
        AsyncMock(return_value=RequestDecision(route="LOOKUP", required_evidence=evidence)),
    )

    tools = [SimpleNamespace(name=name, ainvoke=AsyncMock(return_value='{"documents": []}'))
             for name in tool_names]

    answer = await orchestrator.run_agent("업무 정보를 확인해 줘.", make_user(), tools=tools)
    assert answer == orchestrator.LOOKUP_UNAVAILABLE_MESSAGE


@pytest.mark.asyncio
async def test_multiple_tool_calls_keep_generic_lookup_notice(monkeypatch):
    setup_agent(monkeypatch, side_effect=LookupUnavailable(404, tool_name="get_asset_info"))
    monkeypatch.setattr(
        orchestrator, "classify_request_scope",
        AsyncMock(return_value=RequestDecision(route="LOOKUP", required_evidence=["ASSET_DETAIL"])),
    )
    monkeypatch.setattr(
        orchestrator, "build_execution_middleware",
        Mock(return_value=SimpleNamespace(tool_calls=2)),
    )
    answer = await orchestrator.run_agent(
        "설비 두 건을 조회해 줘.", make_user(),
        tools=[SimpleNamespace(name="get_asset_info")],
    )
    assert answer == orchestrator.LOOKUP_UNAVAILABLE_MESSAGE


def test_asset_prompt_prefers_visible_identifiers():
    content = orchestrator.build_system_message(
        user=make_user(),
        available_tool_names={"search_assets", "get_asset_info"},
    )["content"]

    assert "화면에서 확인 가능한 설비명이나 설비 코드를 우선 질문" in content
    assert "숫자로만 구성되어 있어도 내부 ID로 추정하지 마세요" in content
    assert "답변 저장 시각을 조회 시각으로 대체하지 마세요" in content


@pytest.mark.asyncio
@pytest.mark.parametrize("route,evidence", [
    ("OTHER_ASSIGNEE_LOOKUP", []),
    ("LOOKUP", ["WORKORDER_SEARCH"]),
])
async def test_technician_other_assignee_notice_without_agent(monkeypatch, route, evidence):
    agent = setup_agent(monkeypatch)
    classifier = AsyncMock(return_value=RequestDecision(route=route, required_evidence=evidence))

    monkeypatch.setattr(orchestrator, "classify_request_scope", classifier)
    user = VerifiedUserContext(member_id=10, organization_id=1, role="TECHNICIAN")

    tool = SimpleNamespace(name="get_my_work_orders", ainvoke=AsyncMock())
    answer = await orchestrator.run_agent("다른 팀원의 작업지시 목록을 알려줘.", user, tools=[tool])

    assert answer == orchestrator.TECHNICIAN_WORKORDER_MESSAGE
    assert classifier.call_args.kwargs["role"] == "TECHNICIAN"
    assert classifier.call_args.kwargs["available_tool_names"] == ("get_my_work_orders",)

    orchestrator.create_agent.assert_not_called()
    agent.ainvoke.assert_not_awaited()
    tool.ainvoke.assert_not_awaited()


@pytest.mark.asyncio
@pytest.mark.parametrize("evidence,expected_names", [
    (["ASSET_SEARCH"], {"search_assets"}),
    (["ASSET_DETAIL"], {"search_assets", "get_asset_info"}),
    (["ASSET_SEARCH", "ASSET_DETAIL"], {"search_assets", "get_asset_info"}),
])
async def test_asset_search_avoids_unnecessary_detail_tool(monkeypatch, evidence, expected_names):
    tool_results = [
        ToolMessage(
            name=name,
            tool_call_id=f"call_{name}",
            content=json.dumps({"ok": True, "toolName": name})
        )
        for name in expected_names
    ]

    setup_agent(
        monkeypatch,
        result={
            "messages": [
                *tool_results,
                AIMessage(
                    content="설비 정보",
                    response_metadata={"finish_reason": "stop"}
                ),
            ]
        }
    )

    monkeypatch.setattr(
        orchestrator,
        "classify_request_scope",
        AsyncMock(
            return_value=RequestDecision(
                route="LOOKUP",
                required_evidence=evidence
            )
        ),
    )

    tools = [
        SimpleNamespace(name=name)
        for name in ("search_assets", "get_asset_info")
    ]

    await orchestrator.run_agent("설비 정보를 알려줘.", make_user(), tools=tools)
    assert {t.name for t in orchestrator.create_agent.call_args.kwargs["tools"]} == expected_names

@pytest.mark.asyncio
@pytest.mark.parametrize("route,message", [
    ("IDENTITY", "너는 어떤 기능을 사용할 수 있어?"),
    ("OUT_OF_SCOPE", "오늘 저녁 메뉴를 추천해줘."),
    ("MUTATION_ONLY", "펌프 재고를 100개로 변경해줘."),
])
async def test_standalone_notice_does_not_inherit_document_acl(monkeypatch, route, message):
    from app.schemas.chat import ChatTurn
    from app.conversations.access import mask_inaccessible_messages, REVOKED_MESSAGE

    agent = setup_agent(monkeypatch)
    classify = AsyncMock(return_value=RequestDecision(route=route, required_evidence=[]))
    monkeypatch.setattr(orchestrator, "classify_request_scope", classify)
    history = [
        ChatTurn(role="user", content="문서 요약"),
        ChatTurn(role="assistant", content="비공개 문서 내용"),
    ]
    sources = [{"kind": "access_dependencies", "ids": [12]}]
    answer = await orchestrator.run_agent(
        message, make_user(), history, on_history_discarded=sources.clear,
    )

    classify.assert_awaited_once()
    assert classify.call_args.kwargs["history"] is None
    assert classify.call_args.kwargs["standalone_only"] is True
    assert sources == []
    agent.ainvoke.assert_not_awaited()
    messages = [
        {"role": "assistant", "content": history[-1].content,
         "sources": [{"document_id": 12, "filename": "manual.pdf", "page_number": 1}]},
        {"role": "assistant", "content": answer, "sources": sources},
    ]
    masked = mask_inaccessible_messages(messages, set())
    assert masked[0]["content"] == REVOKED_MESSAGE
    assert masked[1]["content"] == answer


@pytest.mark.asyncio
async def test_standalone_lookup_discards_history_before_collecting_fresh_sources(monkeypatch):
    from app.schemas.chat import ChatTurn
    from app.conversations.access import mask_inaccessible_messages

    agent = setup_agent(monkeypatch)
    classify = AsyncMock(return_value=RequestDecision(
        route="LOOKUP", required_evidence=["INVENTORY_QUANTITY"],
    ))
    monkeypatch.setattr(orchestrator, "classify_request_scope", classify)
    history = [
        ChatTurn(role="user", content="문서 요약"),
        ChatTurn(role="assistant", content="비공개 문서 내용"),
    ]
    sources = [{"kind": "access_dependencies", "ids": [12]}]

    async def execute(payload, **kwargs):
        assert sources == []
        assert payload["messages"][1:] == [
            {"role": "user", "content": "펌프의 현재 재고를 알려줘."},
        ]
        sources.append({"kind": "inventory_read"})
        return {"messages": [
            ToolMessage(name="search_parts", tool_call_id="call_parts",
                        content=json.dumps({"ok": True, "toolName": "search_parts"})),
            AIMessage(content="현재 재고 37개", response_metadata={"finish_reason": "stop"}),
        ]}

    agent.ainvoke.side_effect = execute
    answer = await orchestrator.run_agent(
        "펌프의 현재 재고를 알려줘.", make_user(), history,
        tools=[SimpleNamespace(name="search_parts")],
        on_history_discarded=sources.clear,
    )
    assert classify.await_count == 1
    assert sources == [{"kind": "inventory_read"}]
    from app.conversations.access import INVENTORY_READ, REVOKED_MESSAGE
    messages = [{"role": "assistant", "content": answer, "sources": sources}]
    assert mask_inaccessible_messages(messages, {INVENTORY_READ})[0]["content"] == answer
    assert mask_inaccessible_messages(messages, set())[0]["content"] == REVOKED_MESSAGE


@pytest.mark.asyncio
async def test_contextual_follow_up_retains_inherited_acl(monkeypatch):
    from app.schemas.chat import ChatTurn
    from app.conversations.access import mask_inaccessible_messages, REVOKED_MESSAGE

    agent = setup_agent(monkeypatch, result={"messages": [
        AIMessage(content="이전 문서 요약", response_metadata={"finish_reason": "stop"}),
    ]})
    classify = AsyncMock(side_effect=[
        RequestDecision(route="UNCLEAR", required_evidence=[]),
        RequestDecision(route="DIRECT_ANSWER", required_evidence=[]),
    ])
    monkeypatch.setattr(orchestrator, "classify_request_scope", classify)
    history = [
        ChatTurn(role="user", content="문서 요약"),
        ChatTurn(role="assistant", content="비공개 문서 내용"),
    ]
    sources = [{"kind": "access_dependencies", "ids": [12]}]
    answer = await orchestrator.run_agent(
        "아까 조회한 내용을 다시 설명해줘.", make_user(), history,
        on_history_discarded=sources.clear,
    )
    assert classify.await_count == 2
    assert classify.call_args_list[0].kwargs["history"] is None
    assert classify.call_args_list[1].kwargs["history"] == history
    assert "standalone_only" not in classify.call_args_list[1].kwargs
    assert agent.ainvoke.call_args.args[0]["messages"][1:3] == [
        turn.model_dump() for turn in history
    ]
    assert sources == [{"kind": "access_dependencies", "ids": [12]}]
    messages = [{"role": "assistant", "content": answer, "sources": sources}]
    assert mask_inaccessible_messages(messages, set())[0]["content"] == REVOKED_MESSAGE


@pytest.mark.asyncio
async def test_low_model_budget_keeps_context_and_acl(monkeypatch):
    from app.schemas.chat import ChatTurn

    setup_agent(monkeypatch)
    orchestrator.get_settings.return_value.agent_model_call_limit = 4
    classify = AsyncMock(return_value=RequestDecision(route="IDENTITY", required_evidence=[]))
    monkeypatch.setattr(orchestrator, "classify_request_scope", classify)
    history = [ChatTurn(role="assistant", content="이전 문서 내용")]
    discard = Mock()
    await orchestrator.run_agent(
        "어떤 기능이 있어?", make_user(), history, on_history_discarded=discard,
    )
    classify.assert_awaited_once()
    assert classify.call_args.kwargs["history"] == history
    discard.assert_not_called()


@pytest.mark.asyncio
async def test_run_chat_forwards_history_discard_callback(monkeypatch):
    mock_agent = AsyncMock(return_value="answer")
    monkeypatch.setattr(service, "run_agent", mock_agent)
    discard = Mock()
    await service.run_chat("question", make_user(), on_history_discarded=discard)
    assert mock_agent.call_args.kwargs["on_history_discarded"] is discard
