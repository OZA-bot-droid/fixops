"""요청 파라미터 검증, HTTP 응답"""
from typing import Literal

from fastapi import (
    APIRouter,
    Depends,
    File,
    Form,
    HTTPException,
    UploadFile,
    status,
)
from pydantic import BaseModel
from starlette.concurrency import run_in_threadpool

from app.api.dependencies.authentication import (
    get_verified_access_token,
    require_verified_user,
)
from app.api.dependencies.authorization import authorize_document_management
from app.db.connection import connect_database
from app.documents.service import (
    DocumentReindexConflict,
    deactivate_pdf_document,
    reindex_pdf_document,
    revoke_pdf_document_grant,
    save_pdf_document,
    update_pdf_document_visibility,
    list_documents as get_documents_list,
)
from app.rag.pdf_extractor import MAX_PDF_BYTES, PDFValidationError
from app.schemas.auth import VerifiedUserContext

router = APIRouter(
    prefix="/ai/documents",
    tags=["AI documents"],
)


@router.post("/upload", status_code=status.HTTP_201_CREATED)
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
            detail="Document upload permission denied",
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
            detail="Invalid PDF filename",
        )

    # 10MB를 넘는 파일은 수신 단계에서 거부
    pdf_bytes = await file.read(MAX_PDF_BYTES + 1)

    if len(pdf_bytes) > MAX_PDF_BYTES:
        raise HTTPException(
            status_code=413,
            detail="PDF file is too large",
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
        )

    except PDFValidationError as exc:
        raise HTTPException(
            status_code=422,
            detail=str(exc),
        ) from exc

    return result


@router.get("")
async def list_documents(
    complex_id: int | None = None,
    user: VerifiedUserContext = Depends(require_verified_user),
    access_token: str = Depends(get_verified_access_token),
):
    if user.role != "ADMIN":
        raise HTTPException(
            status_code=403,
            detail="Document management permission denied",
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
            )

    result = await run_in_threadpool(fetch_documents)
    await authorize_document_management(user=user, complex_id=complex_id,
        access_token=access_token, permission_code="AI_DOCUMENT_READ")
    return result


@router.delete(
    "/{document_id}",
    status_code=status.HTTP_204_NO_CONTENT,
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
            detail="Invalid document ID",
        )

    # 문서 관리 작업은 ADMIN에게만 허용
    if user.role != "ADMIN":
        raise HTTPException(
            status_code=403,
            detail="Document deletion permission denied",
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
            detail="Document not found",
        )


@router.delete(
    "/{document_id}/grants/{member_id}",
    status_code=status.HTTP_204_NO_CONTENT,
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
            detail="Invalid document or member ID",
        )

    # 관리자만 문서 접근권한을 변경할 수 있다.
    if user.role != "ADMIN":
        raise HTTPException(
            status_code=403,
            detail="Document management permission denied",
        )

    if user.member_id == member_id:
        raise HTTPException(
            status_code=409,
            detail="Cannot revoke your own document grant",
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


@router.post("/{document_id}/reindex")
async def reindex_document(
    document_id: int,
    complex_id: int | None = None,
    user: VerifiedUserContext = Depends(require_verified_user),
    access_token: str = Depends(get_verified_access_token),
):
    """등록된 RAG 문서의 Embedding을 재생성한다."""

    if document_id <= 0:
        raise HTTPException(
            status_code=422,
            detail="Invalid document ID",
        )

    if user.role != "ADMIN":
        raise HTTPException(
            status_code=403,
            detail="Document management permission denied",
        )

    scope = await authorize_document_management(
        user=user,
        complex_id=complex_id,
        access_token=access_token,
        permission_code="AI_DOCUMENT_WRITE",
    )

    try:
        result = await run_in_threadpool(
            reindex_pdf_document,
            document_id=document_id,
            organization_id=scope.organization_id,
            complex_id=scope.complex_id,
            member_id=scope.member_id,
        )
    except DocumentReindexConflict as exc:
        raise HTTPException(
            status_code=409,
            detail="Document changed during reindex",
        ) from exc

    if result is None:
        raise HTTPException(
            status_code=404,
            detail="Document not found",
        )

    return result


class DocumentVisibilityRequest(BaseModel):
    visibility: Literal["RESTRICTED", "COMPLEX"]


@router.patch("/{document_id}/visibility")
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

    return {
        "document_id": document_id,
        "visibility": body.visibility,
    }
