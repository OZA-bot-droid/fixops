import { useEffect, useRef, useState } from "react";
import { Button, Field, CustomSelect } from "../../../components/ui/index.jsx";
import { getDocumentErrorMessage } from "../util/errors.js";
import AIActionModal from "./AIActionModal.jsx";

import {
  getRagDocuments,
  uploadRagDocument,
  deleteRagDocument,
  updateRagDocumentVisibility,
} from "../api/chatApi.js";

const VISIBILITY_OPTIONS = [
  { value: "RESTRICTED", label: "비공개" },
  { value: "COMPLEX", label: "공개" },
];

export default function RagDocumentPanel({
  organizationId,
  complexId,
  organizationKind,
  role,
  canRead = false,
  canWrite = false,
}) {
  const [file, setFile] = useState(null);
  const [documents, setDocuments] = useState([]);
  const [nextCursor, setNextCursor] = useState(null);
  const [hasMore, setHasMore] = useState(false);
  const [loadingMore, setLoadingMore] = useState(false);
  const [loadingDocuments, setLoadingDocuments] = useState(false);
  const [uploading, setUploading] = useState(false);
  const [processingId, setProcessingId] = useState(null); // 현재 처리 중인 문서 ID
  const [processingType, setProcessingType] = useState(null); // 삭제와 공개 범위 변경 구분
  const [deleteTarget, setDeleteTarget] = useState(null);
  const [message, setMessage] = useState("");
  const [listError, setListError] = useState("");
  const [actionError, setActionError] = useState("");
  const [visibility, setVisibility] = useState("RESTRICTED"); // PDF 공개 범위. 기본값은 제한 문서
  const [visibilityDrafts, setVisibilityDrafts] = useState({});

  const requestGeneration = useRef(0);
  const loadMoreLock = useRef(false);

  const validOrganization =
    organizationId != null &&
    Number.isSafeInteger(Number(organizationId)) &&
    Number(organizationId) > 0;

  const validComplex =
    complexId != null &&
    Number.isSafeInteger(Number(complexId)) &&
    Number(complexId) > 0;

  const validScope =
    validOrganization &&
    ((organizationKind === "FACTORY" && complexId == null) ||
      (organizationKind === "BUILDING" && validComplex));

  // 문서 조회 권한과 등록·수정·삭제 권한을 구분
  const canView = role === "ADMIN" && canRead;
  const canManage = canView && canWrite;
  const busy = uploading || processingId !== null || loadingDocuments;

  useEffect(() => {
    const generation = ++requestGeneration.current;
    setDocuments([]);
    setNextCursor(null);
    setHasMore(false);
    loadMoreLock.current = false;
    setLoadingMore(false);
    setVisibilityDrafts({});
    setMessage("");
    setListError("");
    setActionError("");

    if (!validScope || !canView) {
      setLoadingDocuments(false);
      return () => {
        ++requestGeneration.current;
      };
    }

    setLoadingDocuments(true);
    getRagDocuments({ organizationId, complexId })
      .then((page) => {
        if (requestGeneration.current !== generation) return;
        setDocuments(page.items);
        setNextCursor(page.next_cursor);
        setHasMore(page.has_more);
      })
      .catch((error) => {
        if (requestGeneration.current !== generation) return;
        setListError(
          getDocumentErrorMessage(error, "문서 목록을 불러오지 못했습니다."),
        );
      })
      .finally(() => {
        if (requestGeneration.current === generation)
          setLoadingDocuments(false);
      });
    return () => {
      ++requestGeneration.current;
    };
  }, [organizationId, complexId, organizationKind, validScope, canView]);

  // 문서 관리 권한 회수 시 삭제 확인 Modal 초기화
  useEffect(() => {
    if (!canManage) {
      setDeleteTarget(null);
    }
  }, [canManage]);

  async function refreshDocuments() {
    if (!validScope || !canView) return;

    const generation = ++requestGeneration.current;
    loadMoreLock.current = false;
    setLoadingMore(false);
    setLoadingDocuments(true);
    try {
      const page = await getRagDocuments({ organizationId, complexId });
      if (requestGeneration.current !== generation) return;
      setDocuments(page.items);
      setNextCursor(page.next_cursor);
      setHasMore(page.has_more);
      setVisibilityDrafts({});
      setListError("");
    } finally {
      if (requestGeneration.current === generation) setLoadingDocuments(false);
    }
  }

  async function loadMoreDocuments() {
    if (
      !validScope ||
      !canView ||
      !hasMore ||
      nextCursor == null ||
      loadMoreLock.current ||
      loadingMore ||
      loadingDocuments ||
      busy
    )
      return;

    loadMoreLock.current = true;
    const generation = requestGeneration.current;
    setLoadingMore(true);
    setListError("");
    try {
      const page = await getRagDocuments({
        organizationId,
        complexId,
        cursor: nextCursor,
      });
      if (requestGeneration.current !== generation) return;
      setDocuments((previous) => {
        const seen = new Set(previous.map((item) => item.document_id));
        return [
          ...previous,
          ...page.items.filter((item) => !seen.has(item.document_id)),
        ];
      });
      setNextCursor(page.next_cursor);
      setHasMore(page.has_more);
    } catch (error) {
      if (requestGeneration.current === generation) {
        setListError(
          getDocumentErrorMessage(
            error,
            "다음 문서 목록을 불러오지 못했습니다.",
          ),
        );
      }
    } finally {
      if (requestGeneration.current === generation) {
        loadMoreLock.current = false;
        setLoadingMore(false);
      }
    }
  }

  async function handleUpload(event) {
    event.preventDefault();

    // await 이전에 form 객체를 저장
    const form = event.currentTarget;

    if (!file || !validScope || !canManage || busy) {
      return;
    }

    setUploading(true);
    setActionError("");
    setMessage("");

    let result;

    // 1. PDF 업로드
    try {
      result = await uploadRagDocument({
        file,
        organizationId,
        complexId,
        visibility,
      });
    } catch (error) {
      console.error("[AI] PDF 업로드 실패");

      setActionError(
        getDocumentErrorMessage(error, "PDF 업로드에 실패했습니다."),
      );

      setUploading(false);
      return;
    }

    // 2. 업로드 성공 처리
    setMessage(
      `${result.filename} 등록 완료 ` +
        `(${result.page_count}페이지, ` +
        `${result.chunk_count}청크)`,
    );

    setFile(null);
    setVisibility("RESTRICTED");
    form.reset();

    // 3. 서버에서 최신 문서 목록 조회
    try {
      await refreshDocuments();
    } catch (error) {
      console.error("[AI] 문서 목록 갱신 실패");

      setListError("PDF는 등록되었지만 문서 목록 갱신에 실패했습니다.");
    } finally {
      setUploading(false);
    }
  }

  async function handleVisibilityChange(document) {
    if (!validScope || !canManage || busy) return;

    const nextVisibility =
      visibilityDrafts[document.document_id] ?? document.visibility;

    if (nextVisibility === document.visibility) return;

    setProcessingId(document.document_id);
    setProcessingType("visibility");
    setActionError("");
    setMessage("");

    try {
      const result = await updateRagDocumentVisibility({
        documentId: document.document_id,
        organizationId,
        complexId,
        visibility: nextVisibility,
      });

      setDocuments((previous) =>
        previous.map((item) =>
          item.document_id === document.document_id
            ? { ...item, visibility: result.visibility }
            : item,
        ),
      );

      const visibilityLabel =
        VISIBILITY_OPTIONS.find((option) => option.value === result.visibility)
          ?.label ?? result.visibility;

      setMessage(
        `${document.filename}의 공개 범위를 ` +
          `${visibilityLabel}로 변경했습니다.`,
      );
    } catch (error) {
      setActionError(
        getDocumentErrorMessage(error, "문서 공개 범위 변경에 실패했습니다."),
      );
    } finally {
      setProcessingId(null);
      setProcessingType(null);
    }
  }

  // 삭제 확인 후 API 호출, 목록에서 제거
  async function handleDelete(document) {
    if (!validScope || !canManage || busy) {
      throw new Error("문서를 삭제할 수 없는 상태입니다.");
    }

    setProcessingId(document.document_id);
    setProcessingType("delete");
    setActionError("");
    setMessage("");

    try {
      await deleteRagDocument({
        documentId: document.document_id,
        organizationId,
        complexId,
      });

      setDocuments((previous) =>
        previous.filter((item) => item.document_id !== document.document_id),
      );

      setMessage(`${document.filename} 문서를 삭제했습니다.`);

      try {
        await refreshDocuments();
      } catch {
        setListError("문서는 삭제되었지만 목록 갱신에 실패했습니다.");
      }
    } finally {
      setProcessingId(null);
      setProcessingType(null);
    }
  }

  return (
    <div className="space-y-6">
      {canManage && deleteTarget && (
        <AIActionModal
          key={deleteTarget.document_id}
          action="delete"
          target={deleteTarget}
          targetType="document"
          onClose={() => setDeleteTarget(null)}
          onConfirm={() => handleDelete(deleteTarget)}
        />
      )}

      {!validScope && (
        <div
          role="status"
          className="rounded-lg border border-amber-200 bg-amber-50 p-4 text-sm text-amber-800"
        >
          {organizationKind === "FACTORY"
            ? "공장 조직을 선택해 주세요."
            : "문서 관리에 사용할 단지를 먼저 선택해 주세요."}
        </div>
      )}

      {canManage && (
        <form onSubmit={handleUpload} className="space-y-4">
          <label
            htmlFor="ai-document-file"
            className="block text-sm font-semibold text-fixops-text"
          >
            설비 매뉴얼 PDF
          </label>

          <input
            id="ai-document-file"
            type="file"
            accept=".pdf,application/pdf"
            disabled={busy || !validScope}
            onChange={(event) => setFile(event.target.files?.[0] ?? null)}
            className="block min-w-0 max-w-full w-full rounded-lg border border-fixops-border bg-slate-50 p-3 text-sm text-fixops-text"
          />

          <div className="space-y-2">
            <Field
              id="ai-document-visibility"
              label="AI 검색 공개 범위"
              as="select"
              value={visibility}
              onChange={(event) => setVisibility(event.target.value)}
              disabled={busy || !validScope}
              options={VISIBILITY_OPTIONS}
            />

            <p className="text-xs text-fixops-muted">
              {visibility === "COMPLEX"
                ? "해당 조직·단지의 문서 조회 권한이 있는 ADMIN과 TECHNICIAN이 AI 검색에 사용할 수 있습니다."
                : "문서 조회 권한이 있는 ADMIN과 개별 Grant를 받은 TECHNICIAN만 AI 검색에 사용할 수 있습니다."}
            </p>
          </div>

          <div className="flex justify-end">
            <Button
              variant="primary"
              size="md"
              type="submit"
              disabled={!file || !validScope || busy}
            >
              {uploading ? "업로드 중..." : "PDF 업로드"}
            </Button>
          </div>
        </form>
      )}

      {message && (
        <p role="status" className="text-sm text-green-700">
          {message}
        </p>
      )}

      {actionError && (
        <p role="alert" className="text-sm text-red-600">
          {String(actionError)}
        </p>
      )}

      <div className="border-t border-fixops-border pt-5">
        <h3 className="mb-4 text-sm font-bold text-fixops-text">
          등록된 문서 (현재 {documents.length}건 표시)
        </h3>

        {!validScope ? (
          <p className="rounded-lg bg-slate-50 p-4 text-sm text-fixops-muted">
            문서 조회 범위가 선택되지 않았습니다.
          </p>
        ) : !canView ? (
          <p className="rounded-lg bg-slate-50 p-4 text-sm text-fixops-muted">
            문서 조회 권한이 없습니다.
          </p>
        ) : loadingDocuments && documents.length === 0 ? (
          <p className="rounded-lg bg-slate-50 p-4 text-sm text-fixops-muted">
            문서 목록을 불러오는 중입니다...
          </p>
        ) : documents.length === 0 ? (
          <p className="rounded-lg bg-slate-50 p-4 text-sm text-fixops-muted">
            등록된 문서가 없습니다.
          </p>
        ) : (
          <ul className="space-y-2">
            {documents.map((document) => (
              <li
                key={document.document_id}
                className="rounded-lg border border-fixops-border bg-slate-50 p-4"
              >
                <p className="break-all text-sm font-semibold text-fixops-text">
                  {document.filename}
                </p>

                <p className="mt-1 text-xs text-fixops-muted">
                  문서 ID: {document.document_id}
                </p>

                {!canManage && canView && (
                  <p className="mt-1 text-xs text-fixops-muted">
                    공개 범위:{" "}
                    {VISIBILITY_OPTIONS.find(
                      (option) => option.value === document.visibility,
                    )?.label ?? document.visibility}
                  </p>
                )}

                {canManage && (
                  <div className="mt-3">
                    <p className="mb-1 text-xs text-fixops-muted">공개 범위</p>

                    <div className="flex items-stretch gap-2">
                      <div className="min-w-0 flex-1">
                        <CustomSelect
                          value={
                            visibilityDrafts[document.document_id] ??
                            document.visibility
                          }
                          options={VISIBILITY_OPTIONS}
                          disabled={busy || !validScope}
                          onValueChange={(value) =>
                            setVisibilityDrafts((previous) => ({
                              ...previous,
                              [document.document_id]: value,
                            }))
                          }
                        />
                      </div>

                      <Button
                        variant="primary"
                        size="sm"
                        type="button"
                        onClick={() => handleVisibilityChange(document)}
                        disabled={
                          busy ||
                          !validScope ||
                          (visibilityDrafts[document.document_id] ??
                            document.visibility) === document.visibility
                        }
                      >
                        {processingId === document.document_id &&
                        processingType === "visibility"
                          ? "변경 중..."
                          : "변경"}
                      </Button>

                      <Button
                        variant="danger"
                        size="sm"
                        type="button"
                        disabled={busy || !validScope}
                        onClick={() => setDeleteTarget(document)}
                      >
                        {processingId === document.document_id &&
                        processingType === "delete"
                          ? "삭제 중..."
                          : "삭제"}
                      </Button>
                    </div>
                  </div>
                )}
              </li>
            ))}
          </ul>
        )}

        {listError && validScope && canView && !loadingDocuments && (
          <div className="mt-3 space-y-2">
            <p role="alert" className="text-sm text-red-600">
              {listError}
            </p>
            <Button
              variant="secondary"
              size="sm"
              type="button"
              disabled={busy || loadingMore}
              onClick={() =>
                refreshDocuments().catch((error) =>
                  setListError(
                    getDocumentErrorMessage(error, "목록 갱신에 실패했습니다."),
                  ),
                )
              }
            >
              목록 다시 불러오기
            </Button>
          </div>
        )}

        {hasMore && !loadingDocuments && validScope && canView && (
          <div className="mt-4 flex justify-center">
            <Button
              variant="secondary"
              size="md"
              type="button"
              disabled={busy || loadingMore}
              onClick={loadMoreDocuments}
            >
              {loadingMore ? "불러오는 중..." : "문서 더 보기"}
            </Button>
          </div>
        )}
      </div>
    </div>
  );
}
