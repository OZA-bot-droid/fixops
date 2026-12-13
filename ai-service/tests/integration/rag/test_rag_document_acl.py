import os
from uuid import uuid4

import psycopg
import pytest
from dotenv import load_dotenv

from app.rag.document_models import DocumentChunk
from app.rag.pgvector_store import PgVectorStore
from app.rag.retriever import RagRetriever
from tests.helpers.mock_embedding import MockEmbedding

load_dotenv()


def unique_id() -> int:
    return uuid4().int % (2**62 - 1) + 1


@pytest.fixture
def connection():
    url = os.getenv("RAG_TEST_DATABASE_URL")

    if not url:
        pytest.fail("RAG_TEST_DATABASE_URL is required")

    conn = psycopg.connect(url, autocommit=False)

    try:
        yield conn
    finally:
        conn.rollback()
        conn.close()


@pytest.fixture(params=["vector", "keyword"])
def search_method(request):
    """동일한 문서 ACL을 두 검색 방식에서 검증."""
    return request.param


def prepare_document(connection):
    store = PgVectorStore(connection)

    document_id = unique_id()
    organization_id = unique_id()
    complex_id = unique_id()

    store.register_document(
        document_id=document_id,
        organization_id=organization_id,
        complex_id=complex_id,
        filename="manual.pdf",
    )
    store.update_embedding_identity(
        document_id=document_id,
        organization_id=organization_id,
        complex_id=complex_id,
        embedding_model="text-embedding-3-small",
        embedding_dimension=3,
    )

    store.insert(
        chunk=DocumentChunk(
            document_id=document_id,
            organization_id=organization_id,
            complex_id=complex_id,
            filename="manual.pdf",
            page_number=1,
            chunk_index=0,
            content="Pump maintenance procedure",
        ),
        embedding=[1.0, 0.0, 0.0],
    )

    retriever = RagRetriever(
        store=store,
        embedding_model=MockEmbedding(
            {"pump": [1.0, 0.0, 0.0]}
        ),
    )

    return (
        store,
        retriever,
        document_id,
        organization_id,
        complex_id,
    )


def search_for_member(
    store,
    retriever,
    search_method,
    **params,
):
    """선택된 검색 방식으로 실제 문서 ACL을 검증."""

    if search_method == "keyword":
        return store.search_keywords_for_member(
            embedding_model="text-embedding-3-small",
            embedding_dimension=3,
            **params,
        )

    return retriever.retrieve_for_member(**params)


def test_member_document_access(
    connection,
    search_method,
):
    (
        store,
        retriever,
        document_id,
        organization_id,
        complex_id,
    ) = prepare_document(connection)

    member_id = unique_id()
    other_member_id = unique_id()

    params = {
        "query": "pump",
        "organization_id": organization_id,
        "complex_id": complex_id,
    }

    # 권한이 없는 사용자
    assert search_for_member(
        store,
        retriever,
        search_method,
        role="TECHNICIAN",
        member_id=member_id,
        **params,
    ) == []

    # 권한 부여
    store.grant_document_access(
        document_id=document_id,
        member_id=member_id,
    )

    results = search_for_member(
        store,
        retriever,
        search_method,
        role="TECHNICIAN",
        member_id=member_id,
        **params,
    )

    assert len(results) == 1
    assert results[0].chunk.document_id == document_id

    # 다른 사용자에게는 공개되지 않음
    assert search_for_member(
        store,
        retriever,
        search_method,
        role="TECHNICIAN",
        member_id=other_member_id,
        **params,
    ) == []

    # 권한 회수
    store.revoke_document_access(
        document_id=document_id,
        member_id=member_id,
    )

    assert search_for_member(
        store,
        retriever,
        search_method,
        role="TECHNICIAN",
        member_id=member_id,
        **params,
    ) == []


def test_inactive_document_cannot_be_retrieved(
    connection,
    search_method,
):
    (
        store,
        retriever,
        document_id,
        organization_id,
        complex_id,
    ) = prepare_document(connection)

    member_id = unique_id()

    store.grant_document_access(
        document_id=document_id,
        member_id=member_id,
    )

    store.deactivate_document(
        document_id=document_id,
        organization_id=organization_id,
        complex_id=complex_id,
    )

    results = search_for_member(
        store,
        retriever,
        search_method,
        role="TECHNICIAN",
        query="pump",
        member_id=member_id,
        organization_id=organization_id,
        complex_id=complex_id,
    )

    assert results == []

    remaining_chunks = connection.execute(
        """
        SELECT count(*)
        FROM rag_chunks
        WHERE document_id = %s
        """,
        (document_id,),
    ).fetchone()[0]

    assert remaining_chunks == 0


def test_other_organization_cannot_access_document(
    connection,
    search_method,
):
    (
        store,
        retriever,
        document_id,
        _,
        complex_id,
    ) = prepare_document(connection)

    member_id = unique_id()

    store.grant_document_access(
        document_id=document_id,
        member_id=member_id,
    )

    results = search_for_member(
        store,
        retriever,
        search_method,
        role="TECHNICIAN",
        query="pump",
        member_id=member_id,
        organization_id=unique_id(),
        complex_id=complex_id,
    )

    assert results == []


def test_other_complex_cannot_access_document(
    connection,
    search_method,
):
    (
        store,
        retriever,
        document_id,
        organization_id,
        _,
    ) = prepare_document(connection)

    member_id = unique_id()

    store.grant_document_access(
        document_id=document_id,
        member_id=member_id,
    )

    results = search_for_member(
        store,
        retriever,
        search_method,
        role="TECHNICIAN",
        query="pump",
        member_id=member_id,
        organization_id=organization_id,
        complex_id=unique_id(),
    )

    assert results == []

@pytest.mark.parametrize(
    "visibility, accessible_without_grant",
    [
        ("RESTRICTED", False),
        ("COMPLEX", True),
    ],
)
def test_document_visibility_policy(
    connection,
    search_method,
    visibility: str,
    accessible_without_grant: bool,
):
    store = PgVectorStore(connection)

    document_id = unique_id()
    organization_id = unique_id()
    complex_id = unique_id()
    member_id = unique_id()

    store.register_document(
        document_id=document_id,
        organization_id=organization_id,
        complex_id=complex_id,
        filename="visibility_test.pdf",
        visibility=visibility,
    )
    store.update_embedding_identity(
        document_id=document_id,
        organization_id=organization_id,
        complex_id=complex_id,
        embedding_model="text-embedding-3-small",
        embedding_dimension=3,
    )

    store.insert(
        chunk=DocumentChunk(
            document_id=document_id,
            organization_id=organization_id,
            complex_id=complex_id,
            filename="visibility_test.pdf",
            page_number=1,
            chunk_index=0,
            content="Pump inspection manual",
        ),
        embedding=[1.0, 0.0, 0.0],
    )

    retriever = RagRetriever(
        store=store,
        embedding_model=MockEmbedding(
            {"pump": [1.0, 0.0, 0.0]}
        ),
    )

    params = {
        "query": "pump",
        "member_id": member_id,
        "organization_id": organization_id,
        "complex_id": complex_id,
    }

    # 1. Grant가 없는 경우
    results = search_for_member(
        store,
        retriever,
        search_method,
        role="TECHNICIAN",
        **params,
    )

    if accessible_without_grant:
        assert len(results) == 1
        assert results[0].chunk.document_id == document_id
    else:
        assert results == []

    # 2. 개별 Grant를 부여한 경우
    store.grant_document_access(
        document_id=document_id,
        member_id=member_id,
    )

    # Grant 저장 여부 확인
    grant = connection.execute(
        """
        SELECT document_id, member_id
        FROM rag_document_grants
        WHERE document_id = %s
          AND member_id = %s
        """,
        (document_id, member_id),
    ).fetchone()

    print("DOCUMENT ID:", document_id)
    print("MEMBER ID:", member_id)
    print("GRANT:", grant)

    assert grant is not None

    results = search_for_member(
        store,
        retriever,
        search_method,
        role="TECHNICIAN",
        **params,
    )

    print("SEARCH RESULTS:", results)

    assert len(results) == 1
    assert results[0].chunk.document_id == document_id

    # 3. Grant 회수
    store.revoke_document_access(
        document_id=document_id,
        member_id=member_id,
    )

    results = search_for_member(
        store,
        retriever,
        search_method,
        role="TECHNICIAN",
        **params,
    )

    if visibility == "COMPLEX":
        # 공유 문서는 개별 Grant 회수 후에도 검색 가능
        assert len(results) == 1
        assert results[0].chunk.document_id == document_id
    else:
        # RESTRICTED는 Grant가 없으면 검색 불가
        assert results == []


def test_factory_document_search_requires_grant(
    connection,
    search_method,
):
    store = PgVectorStore(connection)

    organization_id = unique_id()
    document_id = unique_id()
    member_id = unique_id()
    other_member_id = unique_id()

    # FACTORY 문서는 complex_id가 None이다.
    store.register_document(
        document_id=document_id,
        organization_id=organization_id,
        complex_id=None,
        filename="factory_manual.pdf",
    )
    store.update_embedding_identity(
        document_id=document_id,
        organization_id=organization_id,
        complex_id=None,
        embedding_model="text-embedding-3-small",
        embedding_dimension=3,
    )

    store.insert(
        chunk=DocumentChunk(
            document_id=document_id,
            organization_id=organization_id,
            complex_id=None,
            filename="factory_manual.pdf",
            page_number=1,
            chunk_index=0,
            content="펌프 베어링을 정기적으로 점검한다.",
        ),
        embedding=[1.0, 0.0, 0.0],
    )

    retriever = RagRetriever(
        store=store,
        embedding_model=MockEmbedding({
            "펌프 점검": [1.0, 0.0, 0.0],
        }),
    )

    params = {
        "query": "펌프 점검",
        "organization_id": organization_id,
        "complex_id": None,
    }

    # Grant가 없으면 검색할 수 없다.
    assert search_for_member(
        store,
        retriever,
        search_method,
        role="TECHNICIAN",
        member_id=member_id,
        **params,
    ) == []

    store.grant_document_access(
        document_id=document_id,
        member_id=member_id,
    )

    # Grant를 받은 회원은 FACTORY 문서를 검색할 수 있다.
    results = search_for_member(
        store,
        retriever,
        search_method,
        role="TECHNICIAN",
        member_id=member_id,
        **params,
    )

    assert len(results) == 1
    assert results[0].chunk.document_id == document_id
    assert results[0].chunk.complex_id is None

    # 같은 조직이라도 Grant가 없으면 검색할 수 없다.
    assert search_for_member(
        store,
        retriever,
        search_method,
        role="TECHNICIAN",
        member_id=other_member_id,
        **params,
    ) == []

    # 다른 조직 ID에서는 해당 문서를 검색할 수 없다.
    assert search_for_member(
        store,
        retriever,
        search_method,
        role="TECHNICIAN",
        member_id=member_id,
        query="펌프 점검",
        organization_id=unique_id(),
        complex_id=None,
    ) == []

    # BUILDING 범위의 요청으로 FACTORY 문서를 검색할 수 없다.
    assert search_for_member(
        store,
        retriever,
        search_method,
        role="TECHNICIAN",
        member_id=member_id,
        query="펌프 점검",
        organization_id=organization_id,
        complex_id=unique_id(),
    ) == []

def test_admin_only_restricted_search(connection):
    store = PgVectorStore(connection)
    document_id = unique_id()
    organization_id = unique_id()
    member_id = unique_id()
    store.register_document(
        document_id=document_id,
        organization_id=organization_id,
        complex_id=None,
        filename="admin_only.pdf",
        visibility="RESTRICTED",
    )
    store.update_embedding_identity(
        document_id=document_id,
        organization_id=organization_id,
        complex_id=None,
        embedding_model="text-embedding-3-small",
        embedding_dimension=3,
    )
    store.insert(
        chunk=DocumentChunk(
            document_id=document_id,
            organization_id=organization_id,
            complex_id=None,
            filename="admin_only.pdf",
            page_number=1,
            chunk_index=0,
            content="Restricted pump procedure",
        ),
        embedding=[1.0, 0.0, 0.0],
    )
    params = {
        "embedding_model": "text-embedding-3-small",
        "query_embedding": [1.0, 0.0, 0.0],
        "member_id": member_id,
        "organization_id": organization_id,
        "complex_id": None,
    }
    assert len(store.search_for_member(**params, role="ADMIN")) == 1
    assert store.search_for_member(**params, role="TECHNICIAN") == []
    store.grant_document_access(document_id=document_id, member_id=member_id)
    assert len(store.search_for_member(**params, role="TECHNICIAN")) == 1

    # Keyword Search에서도 관리자의 접근 권한 검증
    keyword_params = {
        "query": "pump",
        "embedding_model": "text-embedding-3-small",
        "embedding_dimension": 3,
        "member_id": member_id,
        "organization_id": organization_id,
        "complex_id": None,
    }

    assert len(
        store.search_keywords_for_member(
            **keyword_params,
            role="ADMIN",
        )
    ) == 1

    # 기존 테스트에서 부여한 Grant 회수
    store.revoke_document_access(
        document_id=document_id,
        member_id=member_id,
    )

    assert store.search_keywords_for_member(
        **keyword_params,
        role="TECHNICIAN",
    ) == []

    store.grant_document_access(
        document_id=document_id,
        member_id=member_id,
    )

    assert len(
        store.search_keywords_for_member(
            **keyword_params,
            role="TECHNICIAN",
        )
    ) == 1

def test_retriever_filters_documents_in_database(
    connection,
    search_method,
):
    organization_id = unique_id()
    complex_id = unique_id()

    allowed_id = unique_id()
    denied_id = unique_id()

    store = PgVectorStore(connection)

    for document_id, content in [
        (allowed_id, "허용된 펌프 문서"),
        (denied_id, "비공개 펌프 문서"),
    ]:
        store.register_document(
            document_id=document_id,
            organization_id=organization_id,
            complex_id=complex_id,
            filename="manual.pdf",
        )
        store.update_embedding_identity(
            document_id=document_id,
            organization_id=organization_id,
            complex_id=complex_id,
            embedding_model="text-embedding-3-small",
            embedding_dimension=3,
        )
        store.insert(
            chunk=DocumentChunk(
                document_id=document_id,
                organization_id=organization_id,
                complex_id=complex_id,
                filename="manual.pdf",
                page_number=1,
                chunk_index=0,
                content=content,
            ),
            embedding=[1.0, 0.0, 0.0],
        )

    retriever = RagRetriever(
        store=store,
        embedding_model=MockEmbedding(
            {
                "펌프 점검": [1.0, 0.0, 0.0],
            }
        ),
    )

    member_id = unique_id()
    store.grant_document_access(document_id=allowed_id, member_id=member_id)

    results = search_for_member(
        store,
        retriever,
        search_method,
        query="펌프 점검",
        organization_id=organization_id,
        complex_id=complex_id,
        member_id=member_id,
        role="TECHNICIAN",
        top_k=10,
    )

    assert len(results) == 1
    assert results[0].chunk.document_id == allowed_id
    assert results[0].chunk.content == "허용된 펌프 문서"
