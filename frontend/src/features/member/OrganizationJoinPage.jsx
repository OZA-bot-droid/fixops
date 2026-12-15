import { useRef, useState } from "react";
import { useAuth } from "./AuthProvider";
import { acceptInvitation } from "./organizationApi";
import { explainError } from "../../api/errors";
import { Alert, Button, Card, Field } from "../../components/ui";
import { PageHeader } from "../../components/layout/AppLayout";
import LinkButton from "../../components/ui/LinkButton";

export default function OrganizationJoinPage() {
  const { user, clearAuth } = useAuth();
  const [token, setToken] = useState("");
  const [visible, setVisible] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [acceptedAdmin, setAcceptedAdmin] = useState(false);
  const pending = useRef(false);

  async function submit(e) {
    e.preventDefault();
    if (pending.current || acceptedAdmin || !token.trim()) return;
    pending.current = true;
    setBusy(true);
    setError("");
    try {
      const result = await acceptInvitation(token.trim());
      setToken("");
      setVisible(false);
      if (result?.role === "ADMIN" && result?.status === "PENDING_ACTIVATION") {
        setAcceptedAdmin(true);
        return;
      }
      clearAuth(
        "초대 수락이 완료되었습니다. 새 권한을 적용하려면 다시 로그인해 주세요.",
      );
    } catch (e) {
      setError(explainError(e));
    } finally {
      pending.current = false;
      setBusy(false);
    }
  }

  return (
    <>
      <PageHeader
        title="기존 조직 초대 수락"
        description="조직 관리자에게 받은 초대 코드로 기존 조직에 참여하세요."
      />
      <div className="grid max-w-5xl items-start gap-5 xl:grid-cols-[minmax(0,1fr)_minmax(260px,340px)]">
        <Card className="grid gap-5 p-6 sm:p-7">
          {acceptedAdmin ? (
            <div className="grid gap-4" role="status">
              <Alert tone="success">
                관리자 초대를 정상적으로 수락했습니다.
              </Alert>
              <div className="rounded-xl border border-amber-200 bg-amber-50 p-4">
                <p className="font-semibold text-amber-900">권한 활성화 대기</p>
                <p className="mt-2 text-sm leading-6 text-amber-900">
                  최초 관리자가 담당 범위와 업무 권한을 확정하고 활성화해야
                  조직을 이용할 수 있습니다. 지금은 ADMIN 권한이 부여되지 않은
                  상태입니다.
                </p>
              </div>
              <p className="text-sm text-fixops-muted">
                활성화 완료 안내를 받으면 다시 로그인해 주세요. 같은 초대 코드를
                다시 입력할 필요는 없습니다.
              </p>
              <LinkButton to="/member" variant="secondary">
                대시보드로 돌아가기
              </LinkButton>
            </div>
          ) : (
            <>
              <div>
                <h2 className="text-lg font-bold">초대 코드 입력</h2>
                <p className="mt-2 text-sm leading-6 text-fixops-muted">
                  초대받은 이메일과 현재 계정의 이메일이 일치해야 합니다. 초대
                  코드는 발급 후 24시간 이내에 수락해야 합니다.
                </p>
              </div>
              {user?.email && (
                <div className="rounded-xl border border-fixops-border bg-fixops-background p-4">
                  <p className="text-xs text-fixops-muted">
                    현재 로그인한 이메일
                  </p>
                  <p className="mt-1 break-all text-sm font-semibold">
                    {user.email}
                  </p>
                </div>
              )}
              <form className="grid gap-4" onSubmit={submit}>
                <Field
                  label="초대 코드"
                  type={visible ? "text" : "password"}
                  autoComplete="off"
                  required
                  maxLength={128}
                  value={token}
                  disabled={busy}
                  onChange={(e) => setToken(e.target.value)}
                  placeholder="관리자에게 받은 초대 코드를 입력하세요"
                />
                {error && <Alert tone="error">{error}</Alert>}
                <Button type="submit" disabled={busy || !token.trim()}>
                  {busy ? "초대 확인 중…" : "초대 수락하기"}
                </Button>
              </form>
              <p className="text-xs leading-5 text-fixops-muted">
                초대 코드가 없거나 만료되었다면 조직 관리자에게 새 초대를
                요청하세요. 역할은 초대 정보에 따라 서버에서 결정됩니다.
              </p>
            </>
          )}
        </Card>
        <div className="grid gap-4">
          <Card className="grid gap-4 p-5">
            <h2 className="font-bold">초대 수락 후 진행 절차</h2>
            <div className="grid gap-1">
              <h3 className="text-sm font-semibold">직원·현장 기술자</h3>
              <p className="text-xs leading-5 text-fixops-muted">
                초대 수락 → 조직 소속 활성화 → 다시 로그인
              </p>
            </div>
            <div className="grid gap-1 border-t border-fixops-border pt-4">
              <h3 className="text-sm font-semibold">위임관리자</h3>
              <p className="text-xs leading-5 text-fixops-muted">
                초대 수락 → 최초 관리자의 권한 활성화 → 다시 로그인
              </p>
            </div>
          </Card>
          <Card className="grid gap-3 p-5">
            <h2 className="text-sm font-bold">아파트 입주민이신가요?</h2>
            <p className="text-xs leading-5 text-fixops-muted">
              개인 계정 초대 대신 관리사무소에서 발급한 세대 계정을 이용하세요.
            </p>
            <LinkButton to="/household/activate" variant="secondary">
              세대 계정 활성화
            </LinkButton>
          </Card>
        </div>
      </div>
    </>
  );
}
