import { useRef, useState } from "react";
import { Alert, Button, Field, Modal } from "../../components/ui";
import { explainError } from "../../api/errors";

export default function ConversationActionModal({
  action,
  conversation,
  onClose,
  onConfirm,
}) {
  const [title, setTitle] = useState(conversation.title);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const pendingRef = useRef(false);

  const isDelete = action === "delete";
  const trimmedTitle = title.trim();

  function close() {
    if (!pendingRef.current) {
      onClose();
    }
  }

  async function handleSubmit(event) {
    event.preventDefault();

    if (pendingRef.current) return;

    if (!isDelete && (!trimmedTitle || trimmedTitle.length > 200)) {
      setError("대화 이름은 1~200자로 입력해 주세요.");
      return;
    }

    pendingRef.current = true;
    setBusy(true);
    setError("");

    try {
      await onConfirm(isDelete ? undefined : trimmedTitle);
      onClose();
    } catch (err) {
      setError(explainError(err));
    } finally {
      pendingRef.current = false;
      setBusy(false);
    }
  }

  return (
    <Modal
      open
      title={isDelete ? "대화 삭제" : "대화 이름 수정"}
      description={
        isDelete
          ? "삭제한 대화와 메시지는 복구할 수 없습니다."
          : "대화 목록에 표시할 이름을 변경합니다."
      }
      onClose={close}
    >
      <form onSubmit={handleSubmit} className="grid gap-5">
        {isDelete ? (
          <div className="rounded-lg bg-fixops-background p-4">
            <p className="text-sm text-fixops-text">
              다음 대화를 삭제하시겠습니까?
            </p>

            <p className="mt-2 break-words text-sm font-semibold">
              {conversation.title}
            </p>
          </div>
        ) : (
          <Field
            label="대화 이름"
            value={title}
            onChange={(event) => setTitle(event.target.value)}
            maxLength={200}
            required
            disabled={busy}
            autoFocus
          />
        )}

        {error && <Alert tone="error">{error}</Alert>}

        <div className="flex justify-end gap-2">
          <Button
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
                  trimmedTitle === conversation.title))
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
    </Modal>
  );
}