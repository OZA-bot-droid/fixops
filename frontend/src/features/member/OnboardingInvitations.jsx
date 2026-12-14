import DataTable from "../../components/ui/DataTable";
import ListPager from "../../components/ui/ListPager";
import { useEffect, useState, useRef } from "react";
import { useNavigate } from "react-router-dom";
import { useAuth } from "./AuthProvider";
import * as api from "./memberApi";
import { explainError } from "../../api/errors";
import { Alert, Button, Card, Field, StatusBadge } from "../../components/ui";

export function MyOnboardingInvitations() {
  const { clearAuth } = useAuth();
  const navigate = useNavigate();
  const [items, setItems] = useState([]),
    [error, setError] = useState(""),
    [busy, setBusy] = useState(false);
  const lock = useRef(false);
  const reload = () =>
    api
      .myOnboardingInvitations()
      .then(setItems)
      .catch((e) => setError(explainError(e)));
  useEffect(() => {
    reload();
  }, []);
  if (!items.length && !error) return null;
  return (
    <Card className="grid gap-3 p-6">
      <h2 className="font-bold">조직 개설 초대</h2>
      <p className="text-sm text-fixops-muted">
        인증된 내 이메일로 발급된 초대만 표시됩니다.
      </p>
      {error && <Alert tone="error">{error}</Alert>}
      {!items.length && <p className="text-sm">대기 중인 초대가 없습니다.</p>}
      {items.map((x) => (
        <div
          key={x.id}
          className="grid gap-2 border-t border-fixops-border pt-3"
        >
          <span>
            {x.organization_name} · {x.organization_kind}
          </span>
          <Button
            disabled={busy}
            onClick={async () => {
              if (lock.current) return;
              lock.current = true;
              setBusy(true);
              setError("");
              try {
                const org = await api.acceptOnboardingInvitation(x.id);
                if (org.status === "ACTIVE") {
                  clearAuth(
                    "조직 개설이 완료되었습니다. 다시 로그인해 주세요.",
                  );
                  return;
                }
                navigate(
                  `/complexes/register?organizationId=${encodeURIComponent(org.id)}`,
                );
              } catch (e) {
                setError(explainError(e));
              } finally {
                lock.current = false;
                setBusy(false);
              }
            }}
          >
            초대 수락 및 개설
          </Button>
        </div>
      ))}
      <Button variant="secondary" disabled={busy} onClick={reload}>
        초대 새로고침
      </Button>
    </Card>
  );
}

export function PlatformOnboardingInvitations() {
  const [email, setEmail] = useState(""),
    [name, setName] = useState(""),
    [kind, setKind] = useState("BUILDING");
  const [page, setPage] = useState(0),
    [items, setItems] = useState([]),
    [error, setError] = useState(""),
    [notice, setNotice] = useState(""),
    [busy, setBusy] = useState(false);
  const lock = useRef(false);
  const [loading,setLoading]=useState(true), [loadError,setLoadError]=useState("");
  const requestVersion=useRef(0);
  const reload=async()=>{
    const version=++requestVersion.current;
    setLoading(true);setLoadError("");
    try{const rows=await api.listOnboardingInvitations(page);
      if(version!==requestVersion.current)return;
      if(!Array.isArray(rows)||rows.length>20)throw new Error("INVALID_RESPONSE");
      setItems(rows);
    }catch(e){if(version===requestVersion.current){setItems([]);setLoadError(explainError(e));}}
    finally{if(version===requestVersion.current)setLoading(false);}
  };
  useEffect(() => {
    reload();
    return ()=>{requestVersion.current++;};
  }, [page]);
  async function run(action) {
    if (lock.current) return;
    lock.current = true;
    setBusy(true);
    setError("");
    setNotice("");
    try {
      await action();
      await reload();
    } catch (e) {
      setError(explainError(e));
    } finally {
      lock.current = false;
      setBusy(false);
    }
  }
  return (
    <Card className="mb-6 grid gap-4 p-6">
      <h2 className="font-bold">조직 개설 초대 관리</h2>
      <form
        className="grid gap-3"
        onSubmit={(e) => {
          e.preventDefault();
          run(async () => {
            const r = await api.issueOnboardingInvitation({
              email: email.trim(),
              name: name.trim(),
              kind,
            });
            setNotice(
              r.emailSent
                ? "초대 및 이메일 발송 완료"
                : "초대 등록 완료. 이메일은 발송되지 않았으므로 대상자에게 별도로 알려 주세요.",
            );
            setEmail("");
            setName("");
          });
        }}
      >
        <Field
          label="초대 대상 이메일"
          type="email"
          required
          maxLength={255}
          value={email}
          onChange={(e) => setEmail(e.target.value)}
        />
        <Field
          label="사전 승인 조직명"
          required
          maxLength={200}
          value={name}
          onChange={(e) => setName(e.target.value)}
        />
        <Field
          label="산업 유형"
          as="select"
          value={kind}
          onChange={(e) => setKind(e.target.value)}
        >
          <option value="BUILDING">공동주택</option>
          <option value="FACTORY">공장</option>
        </Field>
        <Alert>
          공장 조직은 수락 시 활성화됩니다. 공동주택은 단지 관리권 심사를
          통과해야 활성화됩니다.
        </Alert>
        <Button type="submit" disabled={busy}>
          72시간 조직 개설 초대 발급
        </Button>
      </form>
      {error && <Alert tone="error">{error}</Alert>}
      {notice && <Alert tone="success">{notice}</Alert>}
      <div className="flex items-center justify-between gap-2"><h3 className="font-semibold">발급된 초대</h3><Button variant="secondary" disabled={busy||loading} onClick={reload}>새로고침</Button></div>
      {loading&&<p role="status" className="text-sm text-fixops-muted">조회 중…</p>}
      {loadError&&<Alert tone="error">{loadError}</Alert>}
      {!loading&&!loadError&&!items.length&&<p className="text-sm text-fixops-muted">이 페이지에 초대가 없습니다.</p>}
      {!loading&&!loadError&&items.length>0&&<DataTable label="조직 개설 초대 목록" rows={items} columns={[
        ["조직명",x=><span className="font-semibold">{x.organization_name}</span>],
        ["초대 대상",x=><span className="break-all whitespace-normal">{x.invitee_email}</span>],
        ["상태",x=><StatusBadge status={x.status} label={x.status==="PENDING"?"수락 대기":x.status==="REVOKED"?"초대 회수":undefined}/>],
        ["관리",x=>x.status==="PENDING"?<Button variant="secondary" disabled={busy||loading} onClick={()=>run(()=>api.revokeOnboardingInvitation(x.id))}>초대 회수</Button>:"—"]
      ]}/>}
      <ListPager mode="array" page={page} size={20} count={items.length} loading={loading} error={loadError} busy={busy} onPage={setPage} label="조직 개설 초대 목록 페이지"/>
    </Card>
  );
}
