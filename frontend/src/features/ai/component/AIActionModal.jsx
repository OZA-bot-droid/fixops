import { useEffect, useRef, useState } from "react";
import { createPortal } from "react-dom";
import {
  Alert,
  Button,
  Field,
  Modal,
} from "../../../components/ui/index.jsx";
import {
  getAIErrorMessage,
  getDocumentErrorMessage,
} from "../util/errors.js";

export default function AIActionModal({
  action,
  target,
  targetType = "conversation",
  onClose,
  onConfirm,
}) {
  const isDocument = targetType === "document";
  const isDelete = action === "delete";
  const targetName = isDocument ? target.filename : target.title;
  const targetLabel = isDocument ? "문서" : "대화";

  const [title, setTitle] = useState(targetName);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");

  const pendingRef = useRef(false);
  const cancelButtonRef = useRef(null);

  const trimmedTitle = title.trim();

  useEffect(() => {
    if (!isDelete) return;

    const previousFocus = document.activeElement;

    cancelButtonRef.current?.focus();

    return () => {
      if (previousFocus?.isConnected) {
        previousFocus.focus();
      }
    };
  }, [isDelete]);

  function close() {
    if (!pendingRef.current) {
      onClose();
    }
  }

  async function handleSubmit(event) {
    event.preventDefault();

    if (pendingRef.current) return;

    if (
      !isDelete &&
      (!trimmedTitle || trimmedTitle.length > 200)
    ) {
      setError("대화 이름은 1~200자로 입력해 주세요.");
      return;
    }

    pendingRef.current = true;
    setBusy(true);
    setError("");

    try {
      await onConfirm(
        isDelete ? undefined : trimmedTitle
      );

      onClose();
    } catch (err) {
      setError(
        isDocument
          ? getDocumentErrorMessage(
              err,
              "문서 삭제에 실패했습니다."
            )
          : getAIErrorMessage(err)
      );
    } finally {
      pendingRef.current = false;
      setBusy(false);
    }
  }

  return createPortal(
    <Modal
      open
      title={
        isDelete
          ? `${targetLabel} 삭제`
          : "대화 이름 수정"
      }
      description={
        isDelete
          ? isDocument
            ? "삭제한 문서는 AI 검색에서 제외됩니다."
            : "삭제한 대화와 메시지는 복구할 수 없습니다."
          : "대화 목록에 표시할 이름을 변경합니다."
      }
      onClose={close}
    >
      <form
        onSubmit={handleSubmit}
        className="grid gap-5"
      >
        {isDelete ? (
          <div className="rounded-lg bg-fixops-background p-4">
            <p className="text-sm text-fixops-text">
              {isDocument
                ? "다음 문서를 삭제하시겠습니까?"
                : "다음 대화를 삭제하시겠습니까?"}
            </p>

            <p className="mt-2 break-words text-sm font-semibold">
              {targetName}
            </p>
          </div>
        ) : (
          <Field
            label="대화 이름"
            value={title}
            onChange={(event) =>
              setTitle(event.target.value)
            }
            maxLength={200}
            required
            disabled={busy}
            autoFocus
          />
        )}

        {error && (
          <Alert tone="error">{error}</Alert>
        )}

        <div className="flex justify-end gap-2">
          <Button
            ref={cancelButtonRef}
            variant="secondary"
            type="button"
            onClick={close}
            disabled={busy}
          >
            취소
          </Button>

          <Button
            variant={isDelete ? "danger" : "primary"}
            type="submit"
            disabled={
              busy ||
              (!isDelete &&
                (!trimmedTitle ||
                  trimmedTitle === targetName))
            }
          >
            {busy
              ? "처리 중..."
              : isDelete
                ? "삭제"
                : "저장"}
          </Button>
        </div>
      </form>
    </Modal>,
    document.body,
  );
}