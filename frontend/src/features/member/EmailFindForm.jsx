import { useRef, useState } from "react";
import { Link } from "react-router-dom";
import { Alert, Button, Field } from "../../components/ui";
import { authHttp } from "../../api/authSession";

export default function EmailFindForm() {
  const [name, setName] = useState("");
  const [phone, setPhone] = useState("");
  const [challenge, setChallenge] = useState(null);
  const [code, setCode] = useState("");
  const [result, setResult] = useState("");
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  const lock = useRef(false);
  const valid = name.trim().length > 0 && phone.trim().length >= 9;
  async function submit(e) {
    e.preventDefault();
    if (lock.current || !valid || (challenge && !/^\d{6}$/.test(code))) return;
    lock.current = true;
    setBusy(true);
    setError("");
    try {
      const response = challenge
        ? await authHttp.post("/members/email/find/verify", {
            name: name.trim(),
            phone: phone.trim(),
            challengeId: challenge.challengeId,
            code,
          })
        : await authHttp.post("/members/email/find/request", {
            phone: phone.trim(),
          });
      const data = response.data?.data;
      if (!challenge) {
        if (!data?.challengeId) throw new Error("INVALID_RESPONSE");
        setChallenge(data);
        setCode("");
      } else if (data?.verified && data.maskedEmail) {
        setResult(data.maskedEmail);
        setChallenge(null);
        setCode("");
        setPhone("");
        setName("");
      } else {
        setError(
          "인증번호 또는 계정 정보를 확인해 주세요. 만료되었거나 일치하지 않으면 다시 요청해 주세요.",
        );
        setCode("");
      }
    } catch (err) {
      setError(
        err?.response?.status === 429
          ? "요청이 너무 많습니다. 잠시 후 다시 시도해 주세요."
          : "요청을 처리하지 못했습니다. 입력 정보와 인증 서비스 상태를 확인해 주세요.",
      );
    } finally {
      lock.current = false;
      setBusy(false);
    }
  }
  function reset() {
    setChallenge(null);
    setCode("");
    setError("");
  }
  return (
    <div className="grid gap-5">
      {result ? (
        <>
          <Alert tone="success">
            가입 이메일 확인 결과: <strong>{result}</strong>
          </Alert>
          <p className="text-sm text-fixops-muted">
            개인정보 보호를 위해 일부만 표시합니다. 이메일 전체 주소가 기억나지
            않으면 운영 담당자에게 문의하세요.
          </p>
          <Link
            to="/forgot-password"
            className="text-center text-sm font-semibold text-fixops-primary"
          >
            비밀번호 재설정
          </Link>
          <Button
            variant="secondary"
            onClick={() => {
              setResult("");
              reset();
            }}
          >
            다시 찾기
          </Button>
        </>
      ) : (
        <form className="grid gap-5" onSubmit={submit}>
          <Field
            label="가입 시 등록한 이름"
            value={name}
            onChange={(e) => setName(e.target.value)}
            maxLength={100}
            autoComplete="name"
            required
            disabled={busy || !!challenge}
          />
          <Field
            label="인증된 휴대전화 번호"
            type="tel"
            autoComplete="tel"
            value={phone}
            onChange={(e) => setPhone(e.target.value)}
            maxLength={30}
            required
            disabled={busy || !!challenge}
            placeholder="010-0000-0000"
          />
          {challenge && (
            <>
              <Alert>
                계정에 등록된 번호라면 인증번호가 발송됩니다. 유효시간은
                5분입니다.
              </Alert>
              {challenge.demoCode && (
                <Alert>시연용 인증번호: {challenge.demoCode}</Alert>
              )}
              <Field
                label="인증번호 6자리"
                value={code}
                onChange={(e) =>
                  setCode(e.target.value.replace(/\D/g, "").slice(0, 6))
                }
                inputMode="numeric"
                autoComplete="one-time-code"
                maxLength={6}
                required
                disabled={busy}
              />
            </>
          )}
          {error && <Alert tone="error">{error}</Alert>}
          <Button
            type="submit"
            disabled={busy || !valid || (!!challenge && !/^\d{6}$/.test(code))}
          >
            {busy ? "처리 중…" : challenge ? "이메일 찾기" : "인증번호 요청"}
          </Button>
          {challenge && (
            <Button
              type="button"
              variant="secondary"
              disabled={busy}
              onClick={reset}
            >
              정보 수정 / 다시 요청
            </Button>
          )}
          <p className="text-xs text-fixops-muted">
            프로필에서 직접 인증한 휴대전화 번호만 사용할 수 있습니다. 입주자
            명부 연락처는 사용되지 않습니다.
          </p>
        </form>
      )}
    </div>
  );
}
