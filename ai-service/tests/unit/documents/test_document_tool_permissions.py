"""AI 문서 Tool의 역할별 노출 정책 테스트."""

from unittest.mock import AsyncMock

import pytest
from fastapi import HTTPException

from app.agent.tools.document_tools import create_document_tools
from app.schemas.auth import VerifiedUserContext


def make_tools(role: str):
    user = VerifiedUserContext(
        member_id=10,
        organization_id=20,
        role=role,
    )

    return create_document_tools(
        user=user,
        complex_id=None,
        access_token="test-token",
        top_k=3,
        sources=[],
    )


def test_admin_has_document_read_tools():
    """ADMIN은 접근 범위 내 문서 검색, 목록 및 요약 조회가 가능하다."""
    tools = make_tools("ADMIN")

    names = {tool.name for tool in tools}

    assert names == {
        "search_facility_manuals",
        "list_facility_documents",
        "summarize_facility_documents",
    }


def test_technician_has_scoped_document_read_tools():
    """TECHNICIAN은 자신의 접근 범위 내 문서 조회 Tool을 사용할 수 있다."""
    tools = make_tools("TECHNICIAN")

    names = {tool.name for tool in tools}

    assert names == {
        "search_facility_manuals",
        "list_facility_documents",
        "summarize_facility_documents",
    }


@pytest.mark.asyncio
async def test_admin_listing_tool_checks_scope(monkeypatch):
    """관리자 목록 Tool은 실행 시 권한을 재검증한다."""
    from app.agent.tools import document_tools

    async def deny_scope(**kwargs):
        raise HTTPException(
            status_code=403,
            detail="Access denied",
        )

    monkeypatch.setattr(
        document_tools,
        "authorize_document_management",
        deny_scope,
    )

    tools = make_tools("ADMIN")
    listing_tool = next(
        tool for tool in tools
        if tool.name == "list_facility_documents"
    )

    with pytest.raises(HTTPException) as exc:
        await listing_tool.ainvoke({})

    assert exc.value.status_code == 403


@pytest.mark.asyncio
async def test_search_tool_denied_scope_never_queries_documents(monkeypatch):
    """권한 검증 실패 시 RAG 검색을 실행하지 않는다."""
    from app.agent.tools import document_tools

    async def deny_scope(**kwargs):
        raise HTTPException(
            status_code=403,
            detail="Access denied",
        )

    def forbidden_retrieval(**kwargs):
        raise AssertionError(
            "RAG retrieval must not run before authorization"
        )

    monkeypatch.setattr(
        document_tools,
        "authorize_document_access",
        deny_scope,
    )

    monkeypatch.setattr(
        document_tools,
        "retrieve_member_evidence",
        forbidden_retrieval,
    )

    search_tool = next(
        tool for tool in make_tools("TECHNICIAN")
        if tool.name == "search_facility_manuals"
    )

    with pytest.raises(HTTPException) as exc:
        await search_tool.ainvoke({"query": "Pump manual"})

    assert exc.value.status_code == 403


def test_general_user_has_no_document_tools():
    """Resident/member role is not authorized to use AI document tools."""
    assert make_tools("USER") == []


from contextlib import nullcontext
from types import SimpleNamespace


@pytest.mark.asyncio
@pytest.mark.parametrize("documents", [
    [],
    [{
        "document_id": 100,
        "filename": "manual.pdf",
        "visibility": "RESTRICTED",
    }],
])
async def test_admin_listing_records_successful_execution(
    monkeypatch,
    documents,
):
    from app.agent.tools import document_tools

    executed_tools = set()
    sources = []

    async def allow_scope(**kwargs):
        return SimpleNamespace(
            member_id=10,
            organization_id=20,
            complex_id=None,
        )

    monkeypatch.setattr(
        document_tools,
        "authorize_document_management",
        allow_scope,
    )
    monkeypatch.setattr(
        document_tools,
        "connect_database",
        lambda: nullcontext(object()),
    )
    monkeypatch.setattr(
        document_tools,
        "get_accessible_documents",
        lambda connection, **kwargs: documents,
    )

    acl_check = AsyncMock()

    monkeypatch.setattr(
        document_tools,
        "require_document_acl",
        acl_check,
    )

    user = VerifiedUserContext(
        member_id=10,
        organization_id=20,
        role="ADMIN",
    )

    tools = create_document_tools(
        user=user,
        complex_id=None,
        access_token="test-token",
        top_k=3,
        sources=sources,
        executed_tools=executed_tools,
    )

    listing_tool = next(
        tool for tool in tools
        if tool.name == "list_facility_documents"
    )

    await listing_tool.ainvoke({})

    assert executed_tools == {"list_facility_documents"}

    # 목록 조회는 페이지 출처 대신 ADMIN 접근 의존성을 기록한다.
    assert sources == [{
        "kind": "document_listing",
        "listing_role": "ADMIN",
        "document_ids": [document["document_id"] for document in documents],
    }]

    acl_check.assert_awaited_once_with(
        user,
        None,
        sources,
    )


@pytest.mark.asyncio
async def test_denied_listing_does_not_record_execution(
    monkeypatch,
):
    from app.agent.tools import document_tools

    executed_tools = set()

    async def deny_scope(**kwargs):
        raise HTTPException(
            status_code=403,
            detail="Access denied",
        )

    monkeypatch.setattr(
        document_tools,
        "authorize_document_management",
        deny_scope,
    )

    tools = create_document_tools(
        user=VerifiedUserContext(
            member_id=10,
            organization_id=20,
            role="ADMIN",
        ),
        complex_id=None,
        access_token="test-token",
        top_k=3,
        sources=[],
        executed_tools=executed_tools,
    )

    listing_tool = next(
        tool for tool in tools
        if tool.name == "list_facility_documents"
    )

    with pytest.raises(HTTPException) as exc:
        await listing_tool.ainvoke({})

    assert exc.value.status_code == 403
    assert executed_tools == set()


@pytest.mark.asyncio
async def test_admin_search_revoked_after_retrieval(monkeypatch):
    from unittest.mock import AsyncMock, Mock, call

    from app.agent.tools import document_tools

    scope = SimpleNamespace(member_id=10, organization_id=20, complex_id=None)
    check = AsyncMock(side_effect=[scope, HTTPException(status_code=403)])
    settings = Mock(return_value=SimpleNamespace(rag_min_similarity=0.5))
    retrieval = AsyncMock(return_value=[{"document_id": 100, "text": "private manual"}])
    evidence = Mock(side_effect=AssertionError("Revoked evidence must not reach the agent"))
    monkeypatch.setattr(document_tools, "authorize_document_management", check)
    monkeypatch.setattr(document_tools, "get_settings", settings)
    monkeypatch.setattr(document_tools, "run_in_threadpool", retrieval)
    monkeypatch.setattr(document_tools, "build_evidence_context", evidence)
    sources = []
    executed_tools = set()
    user = VerifiedUserContext(member_id=10, organization_id=20, role="ADMIN")
    tools = create_document_tools(
        user=user, complex_id=None, access_token="fixture", top_k=3,
        sources=sources, executed_tools=executed_tools,
    )
    search_tool = next(tool for tool in tools if tool.name == "search_facility_manuals")

    with pytest.raises(HTTPException) as exc:
        await search_tool.ainvoke({"query": "manual"})

    assert exc.value.status_code == 403
    assert sources == []
    assert executed_tools == set()
    expected_check = call(user=user, complex_id=None, access_token="fixture",
                          permission_code="AI_DOCUMENT_READ")
    assert check.await_args_list == [expected_check, expected_check]
    settings.assert_called_once_with()
    retrieval.assert_awaited_once_with(
        document_tools.retrieve_member_evidence, query="manual",
        member_id=10, organization_id=20, complex_id=None, role="ADMIN",
        top_k=3, min_score=0.5,
    )
    evidence.assert_not_called()


@pytest.mark.asyncio
@pytest.mark.parametrize("role", ["ADMIN", "TECHNICIAN"])
@pytest.mark.parametrize("status_code", [403, 503])
async def test_summary_scope_rechecked_after_retrieval(
    monkeypatch,
    role,
    status_code,
):
    """문서 요약 자료 조회 이후 권한 검증 실패 시 자료 전달을 차단한다."""

    from unittest.mock import AsyncMock, call

    from app.agent.tools import document_tools

    scope = SimpleNamespace(
        member_id=10,
        organization_id=20,
        complex_id=None,
    )

    # 최초 권한 검증은 성공하지만 조회 이후에는 실패
    check = AsyncMock(
        side_effect=[
            scope,
            HTTPException(status_code=status_code),
        ],
    )

    authorization_name = (
        "authorize_document_management"
        if role == "ADMIN"
        else "authorize_document_access"
    )

    monkeypatch.setattr(
        document_tools,
        authorization_name,
        check,
    )

    # DB에서 조회한 문서 요약 자료
    retrieval = AsyncMock(
        return_value={
            "documents": [
                {
                    "document_id": 100,
                    "filename": "manual.pdf",
                    "excerpts": [
                        {
                            "page_number": 1,
                            "text": "Private manual",
                        }
                    ],
                }
            ]
        },
    )

    monkeypatch.setattr(
        document_tools,
        "run_in_threadpool",
        retrieval,
    )

    sources = []
    executed_tools = set()

    user = VerifiedUserContext(
        member_id=10,
        organization_id=20,
        role=role,
    )

    tools = create_document_tools(
        user=user,
        complex_id=None,
        access_token="fixture",
        top_k=3,
        sources=sources,
        executed_tools=executed_tools,
    )

    summary_tool = next(
        tool for tool in tools
        if tool.name == "summarize_facility_documents"
    )

    with pytest.raises(HTTPException) as exc:
        await summary_tool.ainvoke({})

    assert exc.value.status_code == status_code

    # 권한 검증 실패 시 문서 출처와 Tool 실행 성공 기록을 남기지 않음
    assert sources == []
    assert executed_tools == set()

    retrieval.assert_awaited_once()

    expected_params = {
        "user": user,
        "complex_id": None,
        "access_token": "fixture",
    }

    if role == "ADMIN":
        expected_params["permission_code"] = "AI_DOCUMENT_READ"

    expected_check = call(**expected_params)

    assert check.await_args_list == [
        expected_check,
        expected_check,
    ]


@pytest.mark.asyncio
@pytest.mark.parametrize(
    "tool_name, arguments, retrieval_result",
    [
        (
            "search_facility_manuals",
            {"query": "manual"},
            [object()],
        ),
        (
            "list_facility_documents",
            {},
            [{"document_id": 100}],
        ),
        (
            "summarize_facility_documents",
            {},
            {
                "documents": [
                    {
                        "document_id": 100,
                        "filename": "manual.pdf",
                        "excerpts": [
                            {
                                "page_number": 1,
                                "text": "Private manual",
                            }
                        ],
                    }
                ]
            },
        ),
    ],
)
async def test_document_tool_rejects_revoked_acl(
    monkeypatch,
    tool_name,
    arguments,
    retrieval_result,
):
    """문서 ACL 검증 실패 시 근거 및 실행 성공 기록을 남기지 않는다."""
    from unittest.mock import AsyncMock, Mock

    from app.agent.tools import document_tools

    scope = SimpleNamespace(
        member_id=10,
        organization_id=20,
        complex_id=None,
    )

    monkeypatch.setattr(
        document_tools,
        "authorize_document_access",
        AsyncMock(return_value=scope),
    )

    monkeypatch.setattr(
        document_tools,
        "get_settings",
        Mock(
            return_value=SimpleNamespace(
                rag_min_similarity=0.5,
            )
        ),
    )

    monkeypatch.setattr(
        document_tools,
        "run_in_threadpool",
        AsyncMock(return_value=retrieval_result),
    )

    monkeypatch.setattr(
        document_tools,
        "build_evidence_context",
        Mock(return_value=(
            ["Private manual"],
            [{
                "document_id": 100,
                "filename": "manual.pdf",
                "page_number": 1,
            }],
        )),
    )

    acl_check = AsyncMock(
        side_effect=HTTPException(
            status_code=403,
            detail="Document source access changed",
        ),
    )

    monkeypatch.setattr(
        document_tools,
        "require_document_acl",
        acl_check,
    )

    sources = []
    executed_tools = set()

    tools = create_document_tools(
        user=VerifiedUserContext(
            member_id=10,
            organization_id=20,
            role="TECHNICIAN",
        ),
        complex_id=None,
        access_token="fixture",
        top_k=3,
        sources=sources,
        executed_tools=executed_tools,
    )

    selected_tool = next(
        tool for tool in tools
        if tool.name == tool_name
    )

    with pytest.raises(HTTPException) as exc:
        await selected_tool.ainvoke(arguments)

    assert exc.value.status_code == 403
    assert sources == []
    assert executed_tools == set()

    acl_check.assert_awaited_once()
