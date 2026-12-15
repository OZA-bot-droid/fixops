import { useRef, useState } from "react";
import { Alert, Button, Field } from "../../components/ui";
import { authHttp } from "../../api/authSession";
import { useAuth } from "./AuthProvider";

export default function PasswordResetForm() {
  const { loggedIn, loading } = useAuth();
  const [email, setEmail] = useState("");
  const [code, setCode] = useState("");
  const [token, setToken] = useState("");
  const [password, setPassword] = useState("");
  const [confirmation, setConfirmation] = useState("");
  const [step, setStep] = useState("request");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const lock = useRef(false);
  async function submit(event) {
    event.preventDefault();
    if (lock.current || loggedIn || loading) return;
    if (
      step === "confirm" &&
      (password !== confirmation ||
        !password.trim() ||
        password.length < 12 ||
        new TextEncoder().encode(password).length > 72)
    ) {
      setError(
        "새 비밀번호는 12자 이상, UTF-8 72바이트 이하이며 확인 값과 일치해야 합니다.",
      );
      return;
    }
    lock.current = true;
    setBusy(true);
    setError("");
    try {
      if (step === "request") {
        await authHttp.post("/members/password/reset/request", {
          email: email.trim(),
        });
        setStep("verify");
      } else if (step === "verify") {
        const response = await authHttp.post("/members/password/reset/verify", {
          email: email.trim(),
          code,
        });
        const grant = response.data?.data?.token;
        if (!/^[A-Za-z0-9_-]{43}$/.test(grant ?? ""))
          throw new Error("INVALID_RESET_RESPONSE");
        setToken(grant);
        setCode("");
        setStep("confirm");
      } else {
        await authHttp.post("/members/password/reset/confirm", {
          email: email.trim(),
          token: token.trim(),
          newPassword: password,
        });
        setToken("");
        setPassword("");
        setConfirmation("");
        setStep("done");
      }
    } catch (err) {
      const status = err?.response?.status;
      setError(
        status === 429
          ? "요청 횟수를 초과했습니다. 잠시 후 다시 시도해 주세요."
          : status === 400
            ? "입력값 또는 재설정 코드가 올바르지 않거나 만료되었습니다."
            : "요청 결과를 확인하지 못했습니다. 재설정 요청을 다시 진행하거나 로그인 화면에서 확인해 주세요.",
      );
    } finally {
      lock.current = false;
      setBusy(false);
    }
  }
  if (loading) return <Alert>인증 상태 확인 중…</Alert>;
  if (loggedIn)
    return (
      <Alert>
        로그인 중입니다. 계정 설정에서 비밀번호를 변경하거나 로그아웃 후 이용해
        주세요.
      </Alert>
    );
  if (step === "done")
    return (
      <Alert tone="success">
        비밀번호가 변경되었습니다. 모든 기존 세션이 종료되었습니다. 새
        비밀번호로 로그인해 주세요.
      </Alert>
    );
  return (
    <form onSubmit={submit} className="grid gap-5">
      <Field
        label="가입 이메일"
        type="email"
        autoComplete="email"
        maxLength={254}
        required
        value={email}
        disabled={busy || step !== "request"}
        onChange={(e) => setEmail(e.target.value)}
      />
      {step === "verify" && (
        <>
          <Alert>
            인증된 가입 이메일이라면 인증번호가 발송됩니다. 유효시간은
            5분입니다.
          </Alert>
          <Field
            label="인증번호 6자리"
            inputMode="numeric"
            autoComplete="one-time-code"
            required
            pattern="[0-9]{6}"
            maxLength={6}
            value={code}
            disabled={busy}
            onChange={(e) =>
              setCode(e.target.value.replace(/\D/g, "").slice(0, 6))
            }
          />
        </>
      )}
      {step === "confirm" && (
        <>
          <Alert tone="success">
            인증번호 확인 완료. 5분 이내에 새 비밀번호를 설정해 주세요.
          </Alert>
          <Field
            label="새 비밀번호"
            type="password"
            autoComplete="new-password"
            required
            minLength={12}
            maxLength={100}
            value={password}
            disabled={busy}
            onChange={(e) => setPassword(e.target.value)}
          />
          <Field
            label="새 비밀번호 확인"
            type="password"
            autoComplete="new-password"
            required
            value={confirmation}
            disabled={busy}
            onChange={(e) => setConfirmation(e.target.value)}
          />
        </>
      )}
      {error && <Alert tone="error">{error}</Alert>}
      <Button type="submit" disabled={busy}>
        {busy
          ? "처리 중…"
          : step === "request"
            ? "인증번호 발송"
            : step === "verify"
              ? "인증번호 확인"
              : "비밀번호 재설정"}
      </Button>
      {step !== "request" && (
        <Button
          variant="secondary"
          disabled={busy}
          onClick={() => {
            setStep("request");
            setCode("");
            setToken("");
            setPassword("");
            setConfirmation("");
            setError("");
          }}
        >
          이메일 변경 또는 다시 요청
        </Button>
      )}
    </form>
  );
}
