import { useToast } from "../../components/ui/ToastProvider";
import { useEffect, useRef, useState } from "react";
import { Alert, Button, Field } from "../../components/ui";
import { updateProfile } from "./memberApi";
import { changePassword } from "../../api/authSession";

export default function AccountEditFields({ kind, user }) {
  const [name, setName] = useState(user?.name ?? "");
  const [current, setCurrent] = useState("");
  const [next, setNext] = useState("");
  const [confirm, setConfirm] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const { notify } = useToast();
  const lock = useRef(false);
  useEffect(() => {
    setName(user?.name ?? "");
  }, [user?.name]);
  const profile = kind === "profile";
  const valid = profile
    ? name.trim() && name.trim().length <= 100 && name.trim() !== user?.name
    : current &&
      next.length >= 12 &&
      new TextEncoder().encode(next).length <= 72 &&
      next === confirm &&
      next !== current;
  async function submit(event) {
    event.preventDefault();
    if (lock.current || !valid) return;
    lock.current = true;
    setBusy(true);
    setError("");
    try {
      if (profile) {
        await updateProfile(name.trim());
        notify("이름이 변경되었습니다.", { tone: "success" });
      } else await changePassword(current, next);
    } catch (e) {
      const status = e?.response?.status;
      setError(
        status === 429
          ? "요청이 너무 많습니다. 잠시 후 다시 시도해 주세요."
          : profile
            ? "이름을 저장하지 못했습니다. 다시 확인해 주세요."
            : "비밀번호 변경에 실패했습니다. 현재 비밀번호와 새 비밀번호 정책을 확인해 주세요.",
      );
    } finally {
      lock.current = false;
      setBusy(false);
      if (!profile) {
        setCurrent("");
        setNext("");
        setConfirm("");
      }
    }
  }
  return (
    <form onSubmit={submit} className="grid gap-3 mt-4">
      {profile ? (
        <div className="flex items-end gap-3">
          <div className="min-w-0 flex-1">
            <Field
              label="이름"
              value={name}
              onChange={(e) => setName(e.target.value)}
              required
              maxLength={100}
              disabled={busy}
            />
          </div>
          <div className="shrink-0">
            <Button type="submit" disabled={busy || !valid}>
              {busy ? "처리 중…" : "이름 저장"}
            </Button>
          </div>
        </div>
      ) : (
        <>
          <h3 className="text-sm font-semibold">비밀번호 변경</h3>
          <Field
            label="현재 비밀번호"
            type="password"
            autoComplete="current-password"
            value={current}
            onChange={(e) => setCurrent(e.target.value)}
            required
            disabled={busy}
          />
          <Field
            label="새 비밀번호"
            type="password"
            autoComplete="new-password"
            value={next}
            onChange={(e) => setNext(e.target.value)}
            required
            disabled={busy}
            hint="12자 이상의 비밀번호를 입력해 주세요."
            error={next && (next.length < 12
              ? "12자 이상 입력해 주세요."
              : new TextEncoder().encode(next).length > 72
                ? "비밀번호가 너무 깁니다. 길이를 줄여 주세요."
                : next === current ? "현재 비밀번호와 다른 비밀번호를 입력해 주세요." : undefined)}
          />
          <Field
            label="새 비밀번호 확인"
            type="password"
            autoComplete="new-password"
            value={confirm}
            onChange={(e) => setConfirm(e.target.value)}
            required
            disabled={busy}
            hint="새 비밀번호를 한 번 더 입력해 주세요."
            error={
              confirm && next !== confirm
                ? "새 비밀번호가 일치하지 않습니다."
                : undefined
            }
          />
          <Alert>
            변경하면 모든 로그인 세션이 종료됩니다. 다시 로그인해 주세요.
          </Alert>
        </>
      )}
      {error && <Alert tone="error">{error}</Alert>}
      {!profile && <div className="flex justify-end">
        <Button type="submit" disabled={busy || !valid}>
          {busy ? "처리 중…" : "비밀번호 변경"}
        </Button>
      </div>}
    </form>
  );
}
