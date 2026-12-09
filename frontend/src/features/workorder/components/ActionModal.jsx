import { useRef, useState } from "react";
import { Alert, Button, Modal } from "../../../components/ui";
import { message } from "../utils/errors";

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

  // API 요청 성공 후 재제출 방지
  const completed = useRef(false);

  const [busy, setBusy] = useState(false),
    [error, setError] = useState(""),
    [uncertain, setUncertain] = useState(false),
    [blocked, setBlocked] = useState(false);

  async function submit(e) {
    e.preventDefault();

    if (lock.current || blocked || completed.current) {
      return;
    }

    lock.current = true;
    setBusy(true);
    setError("");

    try {
      // 최초 요청인 경우에만 요청 본문 및 멱등성 키 생성
      if (!saved.current) {
        saved.current = {
          body: build(new FormData(e.currentTarget)),
          key: idempotent ? crypto.randomUUID() : null,
        };
      }

      const result = await execute(saved.current.body, saved.current.key);

      // 서버 요청 성공 이후 동일 요청 재실행 금지
      completed.current = true;
      setBlocked(true);
      setUncertain(false);

      try {
        await onSuccess(result);
      } catch {
        setError(
          "서버 요청은 완료됐지만 화면 갱신에 실패했습니다. " +
            "목록을 새로 조회해 주세요.",
        );
      }
    } catch (e) {
      const status = e.response?.status;

      // 요청은 서버에서 처리됐으나 응답이 유실된 경우까지 고려
      const ambiguous =
        !!saved.current && (!e.response || status === 408 || status >= 500);

      if (ambiguous) {
        setUncertain(true);

        if (!idempotent) {
          setBlocked(true);
        }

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
    if (!lock.current) {
      onClose();
    }
  }

  return (
    <Modal open title={title} description={description} onClose={close}>
      <form onSubmit={submit} className="grid gap-4">
        <fieldset
          disabled={busy || uncertain || blocked}
          className="grid max-h-[58vh] gap-4 overflow-y-auto p-1"
        >
          {children}
        </fieldset>

        {error && <Alert tone="error">{error}</Alert>}

        <div className="flex flex-wrap justify-end gap-2">
          <Button
            type="button"
            variant="secondary"
            disabled={busy}
            onClick={close}
          >
            {uncertain || blocked ? "닫고 최신 정보 확인" : "취소"}
          </Button>

          <Button type="submit" disabled={busy || blocked}>
            {busy
              ? "처리 중…"
              : completed.current
                ? "처리 완료"
                : uncertain && idempotent
                  ? "동일 요청 재시도"
                  : "확인"}
          </Button>
        </div>
      </form>
    </Modal>
  );
}
