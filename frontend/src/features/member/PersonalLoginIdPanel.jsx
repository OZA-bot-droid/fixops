import {useRef,useState} from "react";
import {Alert,Button,Field} from "../../components/ui";
import api,{unwrap} from "../../api/client";
import {getGeneration,getSnapshot,acceptPersonalLoginId} from "../../api/authSession";
import {explainError} from "../../api/errors";

export default function PersonalLoginIdPanel({user}){
  const [loginId,setLoginId]=useState(user?.loginId??"");
  const [saved,setSaved]=useState(user?.loginId??"");
  const [password,setPassword]=useState("");
  const [busy,setBusy]=useState(false);
  const [error,setError]=useState("");
  const lock=useRef(false);
  if(user?.accountType==="HOUSEHOLD")return null;
  const existing=user?.loginId||saved;
  const valid=/^(?!hh-)[a-z0-9][a-z0-9_-]{3,29}$/.test(loginId.trim())&&password.length>0&&new TextEncoder().encode(password).length<=72;
  async function submit(e){
    e.preventDefault();if(lock.current||!valid||existing||user?.emailVerified!==true)return;
    lock.current=true;setBusy(true);setError("");const generation=getGeneration();
    try{
      const data=unwrap(await api.post("/members/me/login-id",{loginId:loginId.trim(),currentPassword:password},{headers:{"X-FixOps-CSRF":"1"}}));
      if(getGeneration()!==generation||String(getSnapshot().user?.id)!==String(user.id))return;
      if(data?.loginId!==loginId.trim())throw Error("INVALID_RESPONSE");
      acceptPersonalLoginId(data.loginId,generation,user.id);setSaved(data.loginId);setPassword("");
    }catch(e){setError(explainError(e));}
    finally{lock.current=false;setBusy(false);setPassword("");}
  }
  if(existing)return <Field label="로그인 아이디" value={existing} readOnly/>;
  if(user?.emailVerified!==true)return <p className="text-sm text-fixops-muted">이메일 인증 완료 후 로그인 아이디를 등록할 수 있습니다.</p>;
  return <form onSubmit={submit} className="grid gap-3 border-t border-fixops-border pt-4">
    <Field label="로그인 아이디" value={loginId} onChange={e=>setLoginId(e.target.value.toLowerCase())} required maxLength={30} disabled={busy} hint="영문 소문자·숫자·_·- 4~30자, hh- 제외. 등록 후 변경할 수 없습니다."/>
    <Field label="현재 비밀번호" type="password" autoComplete="current-password" required value={password} onChange={e=>setPassword(e.target.value)} disabled={busy}/>
    {error&&<Alert tone="error">{error}</Alert>}
    <Button type="submit" disabled={busy||!valid}>{busy?"등록 중…":"아이디 등록"}</Button>
  </form>;
}
