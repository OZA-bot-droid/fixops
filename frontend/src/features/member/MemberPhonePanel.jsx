import { useEffect, useRef, useState } from "react";
import api, { unwrap } from "../../api/client";
import { Alert, Button, Field } from "../../components/ui";
import { explainError } from "../../api/errors";

export default function MemberPhonePanel({ user }) {
  const [contact, setContact] = useState(null);
  const [loadError, setLoadError] = useState("");
  const [revision, setRevision] = useState(0);
  const [editing, setEditing] = useState(false);
  const [phone, setPhone] = useState("");
  const [password, setPassword] = useState("");
  const [code, setCode] = useState("");
  const [challenge, setChallenge] = useState(null);
  const [demo, setDemo] = useState("");
  const [error, setError] = useState("");
  const [saved, setSaved] = useState(false);
  const [busy, setBusy] = useState(false);
  const lock = useRef(false);
  useEffect(() => {
    const controller = new AbortController();
    setLoadError("");
    api.get("/members/phone", { signal: controller.signal }).then(unwrap)
      .then(data => { if (!controller.signal.aborted) setContact(data); })
      .catch(e => { if (!controller.signal.aborted) setLoadError(explainError(e)); });
    return () => controller.abort();
  }, [revision, user?.id]);
  function clear() {
    setEditing(false); setPassword(""); setPhone(""); setCode(""); setChallenge(null); setDemo(""); setError("");
  }
  async function submit(e) {
    e.preventDefault();
    if (lock.current || !password || !phone.trim()) return;
    lock.current = true; setBusy(true); setError(""); setSaved(false);
    try {
      if (!challenge) {
        const data = unwrap(await api.post("/members/phone/request", {phone,currentPassword:password}));
        if (!data?.challengeId) throw new Error("INVALID_RESPONSE");
        setChallenge(data.challengeId); setDemo(data.demoCode || "");
        setPassword("");
      } else {
        if (!/^\d{6}$/.test(code)) return;
        const data = unwrap(await api.post("/members/phone/verify", {phone,currentPassword:password,challengeId:challenge,code}));
        if (!data?.verified || !data?.contact?.registered) throw new Error("INVALID_RESPONSE");
        setContact(data.contact); clear(); setSaved(true);
      }
    } catch (e) { setError(explainError(e)); }
    finally { setBusy(false); lock.current = false; setPassword(""); }
  }
  return <section className="grid gap-3 border-t border-fixops-border pt-5">
    <h3 className="text-sm font-semibold">휴대전화 번호</h3>
    {loadError ? <><Alert tone="error">{loadError}</Alert><Button type="button" variant="secondary" onClick={()=>setRevision(v=>v+1)}>다시 조회</Button></> : !contact ? <p role="status" className="text-sm">연락처 조회 중…</p> : <>
      <Field label="등록 연락처" value={contact.registered ? contact.maskedPhone : "미등록"} disabled readOnly/>
      {contact.verificationMode === "DEMO" && <Alert>시연용 인증 연락처입니다. 운영 계정 복구에는 사용할 수 없습니다.</Alert>}
      {saved && <Alert tone="success">휴대전화 번호가 등록되었습니다.</Alert>}
      {!user?.emailVerified ? <Alert>이메일 인증을 먼저 완료해 주세요.</Alert> : !editing ? <Button type="button" variant="secondary" onClick={()=>{setEditing(true);setSaved(false);}}>{contact.registered?"휴대전화 변경":"휴대전화 등록"}</Button> :
      <form className="grid gap-3" onSubmit={submit}>
        <Field label="휴대전화 번호" type="tel" autoComplete="tel" value={phone} onChange={e=>setPhone(e.target.value)} disabled={busy||!!challenge} required maxLength={30}/>
        <Field label="현재 비밀번호" type="password" autoComplete="current-password" value={password} onChange={e=>setPassword(e.target.value)} disabled={busy} required maxLength={100}/>
        {challenge && <><Field label="인증번호 6자리" inputMode="numeric" autoComplete="one-time-code" value={code} onChange={e=>setCode(e.target.value.replace(/\D/g,"").slice(0,6))} disabled={busy} required/><p className="text-xs text-fixops-muted">유효시간 5분. 다시 발급하면 이전 번호는 무효화됩니다.</p></>}
        {demo && <Alert>시연용 인증번호: {demo}</Alert>}
        {error && <Alert tone="error">{error}</Alert>}
        <div className="flex flex-wrap justify-end gap-2">
          <Button type="button" variant="secondary" disabled={busy} onClick={clear}>취소</Button>
          {challenge && <Button type="button" variant="secondary" disabled={busy} onClick={()=>{setChallenge(null);setCode("");setDemo("");setPassword("");setError("");}}>다시 요청</Button>}
          <Button type="submit" disabled={busy||!phone.trim()||!password||(!!challenge&&!/^\d{6}$/.test(code))}>{busy?"처리 중…":challenge?"인증 및 저장":"인증번호 발송"}</Button>
        </div>
      </form>}
    </>}
  </section>;
}
