"""ACL 기반 접근 권한을 적용하여 문서 요약에 필요한 제한된 Chunk를 조회"""

# 한 번의 요약 요청에서 조회할 수 있는 최대 문서 수
MAX_DOCUMENTS = 20

# 문서별 최대 Chunk 조회 개수
MAX_CHUNKS = 3

# Chunk별 최대 문자 수
MAX_CHARS = 400


def fetch_summary_excerpts(
    connection,
    *,
    member_id,
    organization_id,
    complex_id,
    role
):
    """사용자의 Role과 접근 범위를 검증하고 문서 요약에 필요한 Chunk를 반환한다."""

    # 문서 요약이 가능한 Role인지 검증
    if role not in ("ADMIN", "TECHNICIAN"):
        raise ValueError("Invalid document summary role")

    # 회원 및 조직 ID의 유효성을 검증
    if any(type(v) is not int or v <= 0 for v in (member_id, organization_id)):
        raise ValueError("Invalid document scope")

    # 단지 ID가 존재하는 경우 유효성을 검증
    if complex_id is not None and (type(complex_id) is not int or complex_id <= 0):
        raise ValueError("Invalid complex scope")

    # 조직, 단지, Role, Visibility, Grant를 기준으로 접근 가능한 활성 문서와 문서별 Chunk를 조회
    rows = connection.execute(
        """
        WITH eligible AS MATERIALIZED (
            SELECT d.id, d.filename
            FROM rag_documents d
            WHERE d.organization_id = %s
              AND d.complex_id IS NOT DISTINCT FROM %s
              AND d.is_active
              AND (%s = 'ADMIN' OR d.visibility = 'COMPLEX'
                   OR (d.visibility = 'RESTRICTED' AND EXISTS (
                       SELECT 1 FROM rag_document_grants g
                       WHERE g.document_id = d.id AND g.member_id = %s)))
            ORDER BY d.id DESC LIMIT %s
        )
        SELECT d.id, left(d.filename, 255), c.page_number, c.chunk_index, c.content
        FROM eligible d
        LEFT JOIN LATERAL (
            SELECT c.page_number, c.chunk_index, left(c.content, %s) AS content
            FROM rag_chunks c
            WHERE c.document_id = d.id AND c.organization_id = %s
              AND c.complex_id IS NOT DISTINCT FROM %s
            ORDER BY c.page_number, c.chunk_index
            LIMIT %s
        ) c ON TRUE
        ORDER BY d.id DESC, c.page_number, c.chunk_index
        """,
        (
            organization_id,
            complex_id,
            role,
            member_id,
            MAX_DOCUMENTS + 1,
            MAX_CHARS,
            organization_id,
            complex_id,
            MAX_CHUNKS,
        ),
    ).fetchall()

    documents = {}

    # 조회 결과를 문서 ID 기준으로 그룹화하고 유효한 Chunk만 각 문서의 excerpts에 추가
    for doc_id, filename, page, index, content in rows:
        doc = documents.setdefault(
            doc_id,
            {
                "document_id": doc_id,
                "filename": filename,
                "excerpts": [],
            }
        )

        if page is not None and content and content.strip():
            doc["excerpts"].append({
                "page_number": page,
                "chunk_index": index,
                "content": content,
            })

    # 최대 문서 수를 적용하고 조회 결과의 제한 여부를 함께 반환
    return {
        "documents": list(documents.values())[:MAX_DOCUMENTS],
        "truncated": len(documents) > MAX_DOCUMENTS,
        "excerpt_only": True,
    }
