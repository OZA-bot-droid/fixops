import { useEffect, useState } from "react";

import {
  getRagDocuments,
  uploadRagDocument,
  deleteRagDocument,
  reindexRagDocument,
  updateRagDocumentVisibility,
} from "./chatApi";

// FixOps 공통 오류 응답 메시지 추출
function getErrorMessage(error, fallback) {
  const status = error.response?.status;

  const message =
    error.response?.data?.error?.message ??
    error.response?.data?.detail;

  if (status === 422) {
    return (
      typeof message === "string" &&
      message !== "입력값을 확인해 주세요."
        ? message
        : "PDF 파일 형식이나 내용을 확인해 주세요."
    );
  }

  if (status === 413) {
    return "PDF 파일은 10MB 이하만 업로드할 수 있습니다.";
  }

  if (status === 403) {
    return "해당 문서를 관리할 권한이 없습니다.";
  }

  if (status === 503) {
    return "서버 연결에 문제가 있습니다. 잠시 후 다시 시도해 주세요.";
  }

  return typeof message === "string"
    ? message
    : fallback;
}

export default function RagDocumentPanel({
  organizationId,
  complexId,
  organizationKind,
  role,
}) {
  const [file, setFile] = useState(null);
  const [documents, setDocuments] = useState([]);
  const [loadingDocuments, setLoadingDocuments] = useState(false);
  const [uploading, setUploading] = useState(false);
  const [processingId, setProcessingId] = useState(null);       // 현재 처리 중인 문서 ID
  const [processingType, setProcessingType] = useState(null);   // 삭제와 재색인 작업 구분

  const [message, setMessage] = useState("");
  const [listError, setListError] = useState("");
  const [actionError, setActionError] = useState("");
  const [visibility, setVisibility] = useState("RESTRICTED"); // PDF 공개 범위. 기본값은 제한 문서
  const [visibilityDrafts, setVisibilityDrafts] = useState({});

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
    (
      (organizationKind === "FACTORY" && complexId == null) ||
      (organizationKind === "BUILDING" && validComplex)
    );

  const canManage = role === "ADMIN";
  const busy = uploading || processingId !== null;  // 업로드·삭제·재색인 중 다른 관리 작업 차단

  useEffect(() => {
    let cancelled = false;

    setDocuments([]);
    setMessage("");
    setListError("");
    setActionError("");

    if (!validScope) {
      setLoadingDocuments(false);
      return;
    }

    setLoadingDocuments(true);

    getRagDocuments({ organizationId, complexId })
      .then((data) => {
        if (cancelled) return;

        if (!Array.isArray(data)) {
          setListError(
            "문서 목록 응답 형식이 올바르지 않습니다."
          );
          return;
        }

        setDocuments(data);
      })
      .catch((error) => {
        if (cancelled) return;

        setListError(
          getErrorMessage(
            error,
            "문서 목록을 불러오지 못했습니다.",
          )
        );
      })
      .finally(() => {
        if (!cancelled) {
          setLoadingDocuments(false);
        }
      });

    return () => {
      cancelled = true;
    };
  }, [
    organizationId,
    complexId,
    organizationKind,
    validScope,
  ]);

  // 서버의 최신 문서 목록 재조회
  async function refreshDocuments() {
    const data = await getRagDocuments({
      organizationId,
      complexId,
    });

    setDocuments(data);
    setListError("");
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
        console.error("[AI] PDF 업로드 실패:", error);

        setActionError(
          getErrorMessage(
            error,
            "PDF 업로드에 실패했습니다."
          )
        );

        setUploading(false);
        return;
      }

      // 2. 업로드 성공 처리
      setMessage(
        `${result.filename} 등록 완료 ` +
        `(${result.page_count}페이지, ` +
        `${result.chunk_count}청크)`
      );

      setFile(null);
      setVisibility("RESTRICTED");
      form.reset();

      // 3. 서버에서 최신 문서 목록 조회
      try {
        await refreshDocuments();
      } catch (error) {
        console.error("[AI] 문서 목록 갱신 실패:", error);

        setListError(
          "PDF는 등록되었지만 문서 목록 갱신에 실패했습니다."
        );
      } finally {
        setUploading(false);
      }
    }

  async function handleVisibilityChange(document) {
  if (!validScope || !canManage || busy) return;

  const nextVisibility =
    visibilityDrafts[document.document_id] ??
    document.visibility;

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
          : item
      )
    );

    setMessage(
      `${document.filename}의 공개 범위를 ` +
      `${result.visibility}로 변경했습니다.`
    );
  } catch (error) {
    setActionError(
      getErrorMessage(
        error,
        "문서 공개 범위 변경에 실패했습니다."
      )
    );
  } finally {
    setProcessingId(null);
    setProcessingType(null);
  }
}

  // 삭제 확인 후 API 호출, 목록에서 제거
  async function handleDelete(document) {
    if (!validScope || !canManage || busy) return;

    const confirmed = window.confirm(
      `"${document.filename}" 문서를 삭제할까요?\n` +
      "삭제하면 AI 검색에서 제외됩니다."
    );

    if (!confirmed) return;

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
        previous.filter(
          (item) =>
            item.document_id !== document.document_id
        )
      );

      setMessage(
        `${document.filename} 문서를 삭제했습니다.`
      );
    } catch (error) {
      setActionError(
        getErrorMessage(
          error,
          "문서 삭제에 실패했습니다.",
        )
      );
    } finally {
      setProcessingId(null);
      setProcessingType(null);
    }
  }

  // Embedding 재색인 요청, 결과 표시
  async function handleReindex(document) {
    if (!validScope || !canManage || busy) return;

    setProcessingId(document.document_id);
    setProcessingType("reindex");
    setActionError("");
    setMessage("");

    try {
      const result = await reindexRagDocument({
        documentId: document.document_id,
        organizationId,
        complexId,
      });

      setMessage(
        `${document.filename} 재색인 완료 ` +
        `(${result.chunk_count}청크, ` +
        `${result.embedding_dimension}차원)`
      );

      await refreshDocuments();
    } catch (error) {
      setActionError(
        getErrorMessage(
          error,
          "문서 재색인 또는 목록 갱신에 실패했습니다.",
        )
      );
    } finally {
      setProcessingId(null);
      setProcessingType(null);
    }
  }

  return (
    <div className="space-y-6">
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
        <form
          onSubmit={handleUpload}
          className="space-y-4"
        >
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
            onChange={(event) =>
              setFile(event.target.files?.[0] ?? null)
            }
            className="block w-full rounded-lg border border-fixops-border bg-slate-50 p-3 text-sm text-fixops-text"
          />

          <div className="space-y-2">
              <label
                htmlFor="ai-document-visibility"
                className="block text-sm font-semibold text-fixops-text"
              >
                AI 검색 공개 범위
              </label>

              <select
                id="ai-document-visibility"
                value={visibility}
                onChange={(event) =>
                  setVisibility(event.target.value)
                }
                disabled={busy || !validScope}
                className="w-full rounded-lg border border-fixops-border bg-white p-3 text-sm text-fixops-text"
              >
                <option value="RESTRICTED">
                  RESTRICTED - 제한 문서
                </option>
                <option value="COMPLEX">
                  COMPLEX - 조직·단지 공유
                </option>
              </select>

              <p className="text-xs text-fixops-muted">
                {visibility === "COMPLEX"
                  ? "해당 조직·단지의 ADMIN과 TECHNICIAN이 AI 검색에 사용할 수 있습니다."
                  : "개별 Grant를 받은 회원만 AI 검색에 사용할 수 있습니다."}
              </p>
            </div>

          <div className="flex justify-end">
            <button
              type="submit"
              disabled={!file || !validScope || busy}
              className="min-h-10 rounded-lg bg-[#3169F5] px-6 text-sm font-semibold text-white hover:bg-blue-700 disabled:cursor-not-allowed disabled:opacity-50"
            >
              {uploading ? "업로드 중..." : "PDF 업로드"}
            </button>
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
          등록된 문서 ({documents.length})
        </h3>

        {!validScope ? (
          <p className="rounded-lg bg-slate-50 p-4 text-sm text-fixops-muted">
            문서 조회 범위가 선택되지 않았습니다.
          </p>
        ) : loadingDocuments ? (
          <p className="rounded-lg bg-slate-50 p-4 text-sm text-fixops-muted">
            문서 목록을 불러오는 중입니다...
          </p>
        ) : listError ? (
          <p role="alert" className="text-sm text-red-600">
            {listError}
          </p>
        ) : documents.length === 0 ? (
          <p className="rounded-lg bg-slate-50 p-4 text-sm text-fixops-muted">
            등록된 문서가 없습니다.
          </p>
        ) : (
          <ul className="space-y-2">
            {documents.map((document) => {
              const processing =
                processingId === document.document_id;

              return (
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

                  <p className="mt-1 text-xs text-fixops-muted">
                    공개 범위: {document.visibility}
                  </p>

                  {canManage && (
                      <div className="mt-3 flex items-center gap-2">
                        <select
                          aria-label={`${document.filename} 공개 범위`}
                          value={
                            visibilityDrafts[document.document_id] ??
                            document.visibility
                          }
                          onChange={(event) =>
                            setVisibilityDrafts((previous) => ({
                              ...previous,
                              [document.document_id]: event.target.value,
                            }))
                          }
                          disabled={busy || !validScope}
                          className="min-w-0 flex-1 rounded-md border border-fixops-border bg-white px-3 py-2 text-xs"
                        >
                          <option value="RESTRICTED">제한 문서</option>
                          <option value="COMPLEX">조직·단지 공유</option>
                        </select>

                        <button
                          type="button"
                          onClick={() => handleVisibilityChange(document)}
                          disabled={
                            busy ||
                            !validScope ||
                            (visibilityDrafts[document.document_id] ??
                              document.visibility) === document.visibility
                          }
                          className="rounded-md bg-[#3169F5] px-3 py-2 text-xs font-semibold text-white disabled:opacity-50"
                        >
                          {processingId === document.document_id &&
                          processingType === "visibility"
                            ? "변경 중..."
                            : "변경"}
                        </button>
                      </div>
                    )}

                  {canManage && (
                    <div className="mt-3 flex justify-end gap-2">
                      <button
                        type="button"
                        disabled={busy || !validScope}
                        onClick={() => handleReindex(document)}
                        className="rounded-md border border-fixops-border bg-white px-3 py-2 text-xs font-semibold text-fixops-text disabled:opacity-50"
                      >
                        {processing &&
                        processingType === "reindex"
                          ? "재색인 중..."
                          : "재색인"}
                      </button>

                      <button
                        type="button"
                        disabled={busy || !validScope}
                        onClick={() => handleDelete(document)}
                        className="rounded-md border border-red-200 bg-white px-3 py-2 text-xs font-semibold text-red-600 disabled:opacity-50"
                      >
                        {processing &&
                        processingType === "delete"
                          ? "삭제 중..."
                          : "삭제"}
                      </button>
                    </div>
                  )}
                </li>
              );
            })}
          </ul>
        )}
      </div>
    </div>
  );
}
