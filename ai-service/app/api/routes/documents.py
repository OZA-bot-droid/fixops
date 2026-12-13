"""요청 파라미터 검증, HTTP 응답"""
from typing import Literal

from anyio import from_thread
from fastapi import (
    APIRouter,
    Depends,
    File,
    Form,
    HTTPException,
    Query,
    UploadFile,
)
from pydantic import BaseModel
from starlette.concurrency import run_in_threadpool

from app.api.dependencies.authentication import (
    get_verified_access_token,
    require_verified_user,
)
from app.api.dependencies.authorization import authorize_document_management
from app.api.exception_handlers import build_error_response
from app.db.connection import connect_database
from app.documents.service import (
    DuplicateDocumentError,
    deactivate_pdf_document,
    revoke_pdf_document_grant,
    save_pdf_document,
    update_pdf_document_visibility,
)
from app.documents.service import (
    list_documents as get_documents_list,
)
from app.rag.pdf_extractor import MAX_PDF_BYTES, PDFValidationError
from app.rag.pdf_isolation import PDFProcessingBusy, PDFProcessingTimeout
from app.schemas.auth import VerifiedUserContext
from app.schemas.success import SuccessResponse, build_success_response

router = APIRouter(
    prefix="/ai/documents",
    tags=["AI documents"],
)


class DocumentVisibilityRequest(BaseModel):
    visibility: Literal["RESTRICTED", "COMPLEX"]


@router.post(
    "/upload",
    response_model=SuccessResponse[dict],
    status_code=201,
)
async def upload_document(
    file: UploadFile = File(...),
    complex_id: int | None = Form(default=None, gt=0),
    user: VerifiedUserContext = Depends(require_verified_user),
    access_token: str = Depends(get_verified_access_token),
    visibility: Literal["RESTRICTED", "COMPLEX"] = Form(default="RESTRICTED"),
):
    filename = file.filename or ""

    # AI Service의 보수적인 권한 정책 제안
    # Member Service의 내부 API는 단지 소속만 검증하고 PDF 업로드 행위 자체를 승인하지 않기 때문에 별도로 확인
    # TECHNICIAN도 업로드할 수 있게 할지는 팀의 역할 정책에 맞춰 조정
    if user.role != "ADMIN":
        raise HTTPException(
            status_code=403,
            detail="문서 업로드 권한이 거부되었습니다.",
        )

    scope = await authorize_document_management(
        user=user,
        complex_id=complex_id,
        access_token=access_token,
        permission_code="AI_DOCUMENT_WRITE",
    )

    if (
        not filename.lower().endswith(".pdf")
        or "/" in filename
        or "\\" in filename
    ):
        raise HTTPException(
            status_code=422,
            detail="유효하지 않은 PDF 이름 입니다.",
        )

    # 10MB를 넘는 파일은 수신 단계에서 거부
    pdf_bytes = await file.read(MAX_PDF_BYTES + 1)

    if len(pdf_bytes) > MAX_PDF_BYTES:
        raise HTTPException(
            status_code=413,
            detail="PDF 파일이 너무 큽니다.",
        )

    async def reauthorize_upload():
        """PDF 저장 전 현재 문서 쓰기 권한을 재검증."""
        await authorize_document_management(
            user=user,
            complex_id=scope.complex_id,
            access_token=access_token,
            permission_code="AI_DOCUMENT_WRITE",
        )

    try:
        result = await run_in_threadpool(
            save_pdf_document,
            pdf_bytes=pdf_bytes,
            filename=filename,
            organization_id=scope.organization_id,
            complex_id=scope.complex_id,
            member_id=scope.member_id,
            visibility=visibility,
            before_persist=lambda: from_thread.run(
                reauthorize_upload
            ),
        )

    except PDFProcessingBusy as exc:
        raise HTTPException(
            status_code=429,
            detail=str(exc),
            headers={"Retry-After": "5"}
        ) from exc

    except PDFProcessingTimeout as exc:
        raise HTTPException(
            status_code=504,
            detail=str(exc),
        ) from exc

    except DuplicateDocumentError:
        return build_error_response(
            code="DUPLICATE_DOCUMENT",
            message="동일한 PDF가 이미 등록되어 있습니다.",
            status_code=409,
        )

    except PDFValidationError as exc:
        raise HTTPException(
            status_code=422,
            detail=str(exc),
        ) from exc

    return build_success_response(result)


@router.get(
    "",
    response_model=SuccessResponse[dict],
)
async def list_documents(
    complex_id: int | None = None,
    limit: int = Query(default=20, ge=1, le=100),
    cursor: int | None = Query(default=None, gt=0, le=2**63 - 1),
    user: VerifiedUserContext = Depends(require_verified_user),
    access_token: str = Depends(get_verified_access_token),
):
    if user.role != "ADMIN":
        raise HTTPException(
            status_code=403,
            detail="문서 관리 권한이 거부되었습니다.",
        )

    scope = await authorize_document_management(
        user=user,
        complex_id=complex_id,
        access_token=access_token,
        permission_code="AI_DOCUMENT_READ",
    )

    def fetch_documents():
        with connect_database() as connection:
            return get_documents_list(
                connection,
                organization_id=scope.organization_id,
                complex_id=scope.complex_id,
                member_id=scope.member_id,
                limit=limit + 1,
                cursor=cursor,
            )

    rows = await run_in_threadpool(fetch_documents)

    # 문서 목록 조회 이후 현재 접근권한 재검증
    await authorize_document_management(
        user=user,
        complex_id=complex_id,
        access_token=access_token,
        permission_code="AI_DOCUMENT_READ",
    )

    has_more = len(rows) > limit
    documents = rows[:limit]

    return build_success_response({
        "items": [
            {
                **row,
                "document_id": str(row["document_id"]),
            }
            for row in documents
        ],
        "next_cursor": (
            str(documents[-1]["document_id"])
            if has_more
            else None
        ),
        "has_more": has_more,
    })


@router.delete(
    "/{document_id}",
    status_code=204,
)
async def delete_document(
    document_id: int,
    complex_id: int | None = None,
    user: VerifiedUserContext = Depends(require_verified_user),
    access_token: str = Depends(get_verified_access_token),
):
    """권한이 확인된 RAG 문서를 비활성화한다."""

    if document_id <= 0:
        raise HTTPException(
            status_code=422,
            detail="유효하지 않은 문서 ID",
        )

    # 문서 관리 작업은 ADMIN에게만 허용
    if user.role != "ADMIN":
        raise HTTPException(
            status_code=403,
            detail="문서 삭제 권한이 없습니다.",
        )

    # Member Service에서 현재 조직·단지 권한 확인
    scope = await authorize_document_management(
        user=user,
        complex_id=complex_id,
        access_token=access_token,
        permission_code="AI_DOCUMENT_WRITE",
    )

    # DB 문서 범위 및 Grant 확인 후 비활성화
    deleted = await run_in_threadpool(
        deactivate_pdf_document,
        document_id=document_id,
        organization_id=scope.organization_id,
        complex_id=scope.complex_id,
        member_id=scope.member_id,
    )

    if not deleted:
        raise HTTPException(
            status_code=404,
            detail="문서를 찾을 수 없습니다.",
        )


@router.delete(
    "/{document_id}/grants/{member_id}",
    status_code=204,
)
async def revoke_document_grant(
    document_id: int,
    member_id: int,
    complex_id: int | None = None,
    user: VerifiedUserContext = Depends(require_verified_user),
    access_token: str = Depends(get_verified_access_token),
):
    """ADMIN이 대상 회원의 문서 Grant를 회수한다."""

    if document_id <= 0 or member_id <= 0:
        raise HTTPException(
            status_code=422,
            detail="유효하지 않은 문서 혹은 회원입니다.",
        )

    # 관리자만 문서 접근권한을 변경할 수 있다.
    if user.role != "ADMIN":
        raise HTTPException(
            status_code=403,
            detail="문서 관리 권한이 거부되었습니다.",
        )

    # Member Service에서 조직·단지 권한 재확인
    scope = await authorize_document_management(
        user=user,
        complex_id=complex_id,
        access_token=access_token,
        permission_code="AI_DOCUMENT_WRITE",
    )

    revoked = await run_in_threadpool(
        revoke_pdf_document_grant,
        document_id=document_id,
        organization_id=scope.organization_id,
        complex_id=scope.complex_id,
        actor_member_id=scope.member_id,
        target_member_id=member_id,
    )

    if not revoked:
        raise HTTPException(
            status_code=404,
            detail="Document grant not found",
        )


@router.patch(
    "/{document_id}/visibility",
    response_model=SuccessResponse[dict],
)
async def update_document_visibility(
    document_id: int,
    body: DocumentVisibilityRequest,
    complex_id: int | None = None,
    user: VerifiedUserContext = Depends(require_verified_user),
    access_token: str = Depends(get_verified_access_token),
):
    if document_id <= 0:
        raise HTTPException(
            status_code=422,
            detail="Invalid document ID",
        )

    # ADMIN만 변경 가능
    if user.role != "ADMIN":
        raise HTTPException(
            status_code=403,
            detail="Document management permission denied",
        )

    # Member Service에서 조직·단지 권한 확인
    scope = await authorize_document_management(
        user=user,
        complex_id=complex_id,
        access_token=access_token,
        permission_code="AI_DOCUMENT_WRITE",
    )

    updated = await run_in_threadpool(
        update_pdf_document_visibility,
        document_id=document_id,
        organization_id=scope.organization_id,
        complex_id=scope.complex_id,
        visibility=body.visibility,
    )

    if not updated:
        raise HTTPException(
            status_code=404,
            detail="Document not found",
        )

    return build_success_response({
        "document_id": document_id,
        "visibility": body.visibility,
    })
