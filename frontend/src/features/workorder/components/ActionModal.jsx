import { useRef, useState } from "react";
import { Alert, Button, Modal } from "../../../components/ui";
import { message } from "../utils/errors";

// 하나의 확인 모달에서 같은 예약 요청은 동일 key/body를 유지한다.
// 응답이 불명확하면 입력 변경을 금지한다.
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
    saved = useRef(null),
    exitResult = useRef(null),
    closing = useRef(false);

  const [busy, setBusy] = useState(false),
    [error, setError] = useState(""),
    [uncertain, setUncertain] = useState(false),
    [blocked, setBlocked] = useState(false),
    [open, setOpen] = useState(true);

  const refreshRequired = useRef(false);

  async function submit(e) {
    e.preventDefault();

    // 중복 요청 및 닫기 진행 중 제출 방지
    if (lock.current || blocked || closing.current) return;

    lock.current = true;
    setBusy(true);
    setError("");

    try {
      // 동일 요청의 body와 멱등성 키 유지
      if (!saved.current)
        saved.current = {
          body: build(new FormData(e.currentTarget)),
          key: idempotent ? crypto.randomUUID() : null,
        };

      refreshRequired.current = true;

      const result = await execute(saved.current.body, saved.current.key);

      // API 성공 결과 임시 저장
      exitResult.current = { result };

      // 부모 컴포넌트를 즉시 제거하지 않고
      // 공통 Modal의 닫기 애니메이션 실행
      closing.current = true;
      setOpen(false);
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

  // 사용자 닫기 요청
  function close() {
    if (lock.current || closing.current) return;

    closing.current = true;
    setOpen(false);
  }

  function handleExited() {
    const completed = exitResult.current;

    exitResult.current = null;

    if (completed !== null) {
      onSuccess(completed.result);
    } else {
      onClose({
        refresh: refreshRequired.current,
      });
    }
  }

  return (
    <Modal
      open={open}
      title={title}
      description={description}
      onClose={close}
      onExited={handleExited}
    >
      <form onSubmit={submit} className="grid gap-4">
        <fieldset
          disabled={busy || uncertain || !open}
          className="grid max-h-[58vh] gap-4 overflow-y-auto p-1"
        >
          {children}
        </fieldset>

        {error && <Alert tone="error">{error}</Alert>}

        <div className="flex flex-wrap justify-end gap-2">
          <Button
            type="button"
            variant="secondary"
            disabled={busy || !open}
            onClick={close}
          >
            {uncertain ? "닫고 최신 정보 확인" : "취소"}
          </Button>

          <Button type="submit" disabled={busy || blocked || !open}>
            {busy ? "처리 중…" : uncertain ? "동일 요청 재시도" : "확인"}
          </Button>
        </div>
      </form>
    </Modal>
  );
}
