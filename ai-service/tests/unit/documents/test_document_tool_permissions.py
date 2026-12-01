"""AI 문서 Tool의 역할별 노출 정책 테스트."""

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


def test_admin_has_document_management_tool():
    """ADMIN은 문서 검색과 목록 조회가 가능하다."""
    tools = make_tools("ADMIN")

    names = {tool.name for tool in tools}

    assert names == {
        "search_facility_manuals",
        "list_facility_documents",
    }


def test_technician_has_search_and_listing_tools():
    """TECHNICIAN은 관리 목록을 조회할 수 없다."""
    tools = make_tools("TECHNICIAN")

    names = {tool.name for tool in tools}

    assert names == {
        "search_facility_manuals",
        "list_facility_documents",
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
        "authorize_document_access",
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
    """A denied member/complex scope cannot start embedding or DB search."""
    from app.agent.tools import document_tools

    async def deny_scope(**kwargs):
        raise HTTPException(status_code=403, detail="Access denied")

    def forbidden_embedding():
        raise AssertionError("Embedding must not run before authorization")

    def forbidden_connection():
        raise AssertionError("DB must not open before authorization")

    monkeypatch.setattr(document_tools, "authorize_document_access", deny_scope)
    monkeypatch.setattr(document_tools, "get_embedding_model", forbidden_embedding)
    monkeypatch.setattr(document_tools, "connect_database", forbidden_connection)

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
