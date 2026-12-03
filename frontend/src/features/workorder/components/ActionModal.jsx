import { useRef, useState } from "react";
import { Alert, Button, Modal } from "../../../components/ui";
import { message } from "../utils/errors";

// 하나의 확인 모달에서 같은 예약 요청은 동일 key/body를 유지한다. 응답이 불명확하면 입력 변경을 금지한다.
export function ActionModal({
  title,
  description,
  children,
  build,
  execute,
  onClose,
  onSuccess,
  idempotent = false,
  formatError = message,
}) {
  const lock = useRef(false),
    saved = useRef(null);
  const [busy, setBusy] = useState(false),
    [error, setError] = useState(""),
    [uncertain, setUncertain] = useState(false),
    [blocked, setBlocked] = useState(false);
  async function submit(e) {
    e.preventDefault();
    if (lock.current || blocked) return;
    lock.current = true;
    setBusy(true);
    setError("");
    try {
      if (!saved.current)
        saved.current = {
          body: build(new FormData(e.currentTarget)),
          key: idempotent ? crypto.randomUUID() : null,
        };
      const result = await execute(saved.current.body, saved.current.key);
      onSuccess(result);
    } catch (e) {
      const ambiguous =
        !!saved.current && (!e.response || e.response.status >= 500);

      if (ambiguous) {
        setUncertain(true);

        if (!idempotent) setBlocked(true);

        setError(
          `${formatError(e)} 결과가 불명확합니다. ${
            idempotent
              ? "같은 요청으로 재시도할 수 있습니다."
              : "목록을 새로 조회한 후 확인하세요."
          }`,
        );
      } else {
        saved.current = null;
        setUncertain(false);
        setError(formatError(e));
      }
    } finally {
      lock.current = false;
      setBusy(false);
    }
  }
  function close() {
    if (!lock.current) onClose();
  }
  return (
    <Modal open title={title} onClose={close}>
      <form onSubmit={submit} className="grid gap-4">
        {/* 모달 기능 설명 */}
        {description && <Alert>{description}</Alert>}

        <fieldset
          disabled={busy || uncertain}
          className="grid max-h-[58vh] gap-4 overflow-y-auto p-1"
        >
          {children}
        </fieldset>
        {error && <Alert tone="error">{error}</Alert>}
        <div className="flex flex-wrap justify-end gap-2">
          <Button variant="secondary" disabled={busy} onClick={close}>
            {uncertain ? "닫고 최신 정보 확인" : "취소"}
          </Button>
          <Button type="submit" disabled={busy || blocked}>
            {busy ? "처리 중…" : uncertain ? "동일 요청 재시도" : "확인"}
          </Button>
        </div>
      </form>
    </Modal>
  );
}
