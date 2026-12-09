import { memberCapabilities, canEditStaff } from "./memberManagementPolicy.mjs";
import AdminInvitationPanel from "./AdminInvitationPanel";
import { useCallback, useEffect, useRef, useState } from "react";
import { useAuth } from "./AuthProvider";
import { useOrganization } from "./OrganizationProvider";
import * as api from "./organizationApi";
import MemberDetailModal from "./MemberDetailModal";
import { explainError, errorCode } from "../../api/errors";
import {
  Alert,
  Button,
  Card,
  Field,
  Modal,
  StatusBadge,
  EmptyState,
} from "../../components/ui";
import { PageHeader } from "../../components/layout/AppLayout";

const SIZE = 20;
const ROLE_LABELS = {
  ADMIN: "조직 관리자",
  TECHNICIAN: "현장 기술자",
  USER: "일반 사용자",
};
function usePage(load, orgId, revision, enabled = true) {
  const [page, setPage] = useState(0);
  const [result, setResult] = useState({ items: [], loading: true, error: "" });
  useEffect(() => {
    if (!enabled) { setResult({items:[],loading:false,error:""}); return; }
    const controller = new AbortController();
    setResult({ items: [], loading: true, error: "" });
    load(orgId, page, SIZE, controller.signal)
      .then((items) => {
        if (!controller.signal.aborted)
          setResult({ items, loading: false, error: "" });
      })
      .catch((e) => {
        if (!controller.signal.aborted)
          setResult({ items: [], loading: false, error: explainError(e) });
      });
    return () => controller.abort();
  }, [load, orgId, page, revision, enabled]);
  return { ...(enabled?result:{items:[],loading:false,error:""}), page, setPage };
}
function Pager({ data, busy }) {
  return (
    <div className="flex items-center justify-between gap-2">
      <Button
        variant="secondary"
        disabled={busy || data.loading || data.page === 0}
        onClick={() => data.setPage((p) => p - 1)}
      >
        이전
      </Button>
      <span className="text-sm">{data.page + 1} 페이지</span>
      <Button
        variant="secondary"
        disabled={busy || data.loading || data.items.length < SIZE}
        onClick={() => data.setPage((p) => p + 1)}
      >
        다음
      </Button>
    </div>
  );
}
export default function MemberManagementPage() {
  const { user, clearAuth } = useAuth();
  const scope = useOrganization();
  const { activeOrganizationId: orgId, activeOrganizationName, activeOrganizationKind } = scope;
  const caps=memberCapabilities(scope);
  const building = activeOrganizationKind === "BUILDING";
  const inviteRoles = [...(!building&&caps.owner?["USER"]:[]), ...(caps.invite?["TECHNICIAN"]:[])];
  const personalRoles = building ? ["TECHNICIAN"] : ["TECHNICIAN", "USER"];
  const [revision, setRevision] = useState(0);
  const [draftQuery, setDraftQuery] = useState("");
  const [filters, setFilters] = useState({ q: "", role: "", status: "ACTIVE" });
  const loadMembers = useCallback(
    (id, page, size, signal) =>
      api.listMembers(id, page, size, signal, filters),
    [filters],
  );
  const members = usePage(loadMembers, orgId, revision, caps.read);
  const requests = usePage(api.pendingJoinRequests, orgId, revision, caps.owner);
  const [action, setAction] = useState(null);
  const [detailMember, setDetailMember] = useState(null);
  const [role, setRole] = useState("USER");
  const [email, setEmail] = useState("");
  const [invitation, setInvitation] = useState(null);
  const [busy, setBusy] = useState(false);
  const [notice, setNotice] = useState("");
  const [error, setError] = useState("");
  const pending = useRef(false);
  const mounted = useRef(false);
  useEffect(() => {
    mounted.current = true;
    return () => {
      mounted.current = false;
    };
  }, []);
  function allowedAction(a){
    if(a.type==="invite")return inviteRoles.length>0;
    if(a.type==="decision")return caps.owner&&!a.approve;
    return canEditStaff(caps,a.item,a.type);
  }
  function open(next, initialRole = "USER") {
    if(!allowedAction(next))return;
    if (next.item?.account_type === "HOUSEHOLD" && (next.type === "role" || next.type === "remove")) return;
    setError("");
    setNotice("");
    setInvitation(null);
    setEmail("");
    const allowed = next.type === "invite" ? inviteRoles : personalRoles;
    setRole(allowed.includes(initialRole) ? initialRole : "TECHNICIAN");
    setAction({ ...next, organizationId: orgId });
  }
  function close() {
    if (!pending.current) {
      setAction(null);
      setInvitation(null);
      setError("");
    }
  }
  async function confirm(e) {
    e?.preventDefault();
    if (pending.current || !action || !allowedAction(action)) return;
    if (String(action.organizationId) !== String(orgId)) {
      setError("조직이 변경되었습니다. 창을 닫고 다시 선택해 주세요.");
      return;
    }
    if ((action.type === "invite" && !inviteRoles.includes(role)) ||
        (action.type === "role" && !personalRoles.includes(role)) ||
        ((action.type === "role" || action.type === "remove") && action.item?.account_type === "HOUSEHOLD")) return;
    pending.current = true;
    setBusy(true);
    setError("");
    setNotice("");
    const current = action;
    try {
      if (current.type === "invite") {
        const data = await api.inviteMember(orgId, email.trim(), role);
        if (mounted.current) setInvitation(data);
        return;
      }
      if (current.type === "decision")
        await api.decideJoinRequest(orgId, current.item.id, current.approve);
      if (current.type === "role")
        await api.changeMemberRole(orgId, current.item.member_id, role);
      if (current.type === "remove")
        await api.deactivateMember(orgId, current.item.member_id);
      if (!mounted.current) return;
      if (
        current.type === "role" &&
        String(current.item.member_id) === String(user.id) &&
        current.item.role !== role
      ) {
        clearAuth("권한이 변경되었습니다. 다시 로그인해 주세요.");
        return;
      }
      setAction(null);
      setNotice("변경사항을 반영했습니다.");
      setRevision((v) => v + 1);
    } catch (e) {
      if (mounted.current)
        setError(
          errorCode(e) === "INVALID_STATE_TRANSITION"
            ? "현재 상태에서는 변경할 수 없습니다. 마지막 조직 관리자 또는 단지 관리자 보호 조건과 최신 상태를 확인해 주세요."
            : explainError(e),
        );
    } finally {
      pending.current = false;
      if (mounted.current) setBusy(false);
    }
  }
  const title =
    action?.type === "invite"
      ? "구성원 초대"
      : action?.type === "role"
        ? "역할 변경"
        : action?.type === "remove"
          ? "구성원 비활성화"
          : action?.approve
            ? "가입 승인"
            : "가입 거절";
  return (
    <>
      <PageHeader
        title="회원·역할 관리"
        description={activeOrganizationName || "조직 #" + orgId}
        action={
          <Button disabled={busy || !inviteRoles.length} onClick={() => open({ type: "invite" })}>
            구성원 초대
          </Button>
        }
      />
      {notice && <Alert tone="success">{notice}</Alert>}
      {building && <Alert>공동주택 입주민은 세대 계정 관리에서 발급·활성화·퇴거 처리합니다. 개인 업무 계정은 관리자와 기술자 역할만 사용할 수 있습니다.</Alert>}
      <div className="grid gap-6">
        {caps.owner && <AdminInvitationPanel key={String(orgId)} orgId={orgId} kind={activeOrganizationKind} complexes={scope.complexes}/>}
        {caps.owner && <Card className="grid gap-4 p-6">
          <div className="flex items-center justify-between">
            <h2 className="font-bold">가입 승인 대기</h2>
            <Button
              variant="secondary"
              disabled={busy}
              onClick={() => setRevision((v) => v + 1)}
            >
              새로고침
            </Button>
          </div>
          {requests.loading && <p role="status">조회 중…</p>}
          {requests.error && <Alert tone="error">{requests.error}</Alert>}
          {!requests.loading && !requests.error && !requests.items.length && (
            <EmptyState title="승인 대기 신청이 없습니다." />
          )}
          {requests.items.map((item) => (
            <div
              key={item.id}
              className="flex flex-wrap items-center justify-between gap-3 border-t border-fixops-border py-3"
            >
              <div className="min-w-0">
                <p className="font-semibold">
                  {item.display_name || `회원 #${item.member_id}`}
                </p>
                <p className="break-all text-xs text-fixops-muted">
                  {item.email || ""} · 신청 #{item.id}
                </p>
              </div>
              <div className="flex gap-2">
                <Button
                  disabled={true}
                  onClick={() =>
                    open({ type: "decision", item, approve: true })
                  }
                >
                  승인
                </Button>
                <Button
                  variant="secondary"
                  disabled={busy}
                  onClick={() =>
                    open({ type: "decision", item, approve: false })
                  }
                >
                  거절
                </Button>
              </div>
            </div>
          ))}
          <Pager data={requests} busy={busy} />
        </Card>}
        {caps.read && <Card className="grid gap-4 p-6">
          <h2 className="font-bold">구성원 조회</h2>
          <form
            className="grid gap-3 sm:grid-cols-2 xl:grid-cols-[2fr_1fr_1fr_auto]"
            onSubmit={(e) => {
              e.preventDefault();
              members.setPage(0);
              setFilters((f) => ({ ...f, q: draftQuery.trim() }));
            }}
          >
            <Field
              label="이름 또는 이메일"
              value={draftQuery}
              maxLength={200}
              onChange={(e) => setDraftQuery(e.target.value)}
            />
            <Field
              label="역할"
              as="select"
              value={filters.role}
              onChange={(e) => {
                members.setPage(0);
                setFilters((f) => ({ ...f, role: e.target.value }));
              }}
            >
              <option value="">전체 역할</option>
              {Object.entries(ROLE_LABELS).map(([key, label]) => (
                <option key={key} value={key}>
                  {building && key === "USER" ? "세대 사용자" : label}
                </option>
              ))}
            </Field>
            <Field
              label="상태"
              as="select"
              value={filters.status}
              onChange={(e) => {
                members.setPage(0);
                setFilters((f) => ({ ...f, status: e.target.value }));
              }}
            >
              <option value="ACTIVE">활성</option>
              <option value="INACTIVE">비활성</option>
              <option value="ALL">전체</option>
            </Field>
            <div className="flex flex-wrap items-end gap-2">
              <Button type="submit" disabled={busy}>
                검색
              </Button>
              <Button
                type="button"
                variant="secondary"
                disabled={busy}
                onClick={() => {
                  setDraftQuery("");
                  members.setPage(0);
                  setFilters({ q: "", role: "", status: "ACTIVE" });
                }}
              >
                초기화
              </Button>
            </div>
          </form>
          {members.loading && <p role="status">조회 중…</p>}
          {members.error && <Alert tone="error">{members.error}</Alert>}
          {!members.loading && !members.error && !members.items.length && (
            <EmptyState
              title="검색 결과가 없습니다."
              message="검색어 또는 필터 조건을 변경해 주세요."
            />
          )}
          {members.items.map((item) => (
            <div
              key={item.membership_id}
              className="flex flex-wrap items-center justify-between gap-3 border-t border-fixops-border py-3"
            >
              <div className="min-w-0">
                <p className="font-semibold">
                  {item.display_name} · {item.account_type === "HOUSEHOLD" ? "세대 사용자" : ROLE_LABELS[item.role] || item.role}{" "}
                  <StatusBadge status={item.status} />
                </p>
                <p className="break-all text-xs text-fixops-muted">
                  {item.account_type === "HOUSEHOLD" ? "세대 계정 관리에서 발급·퇴거 처리" : item.email}
                </p>
              </div>
              <div className="flex flex-wrap gap-2">
                <Button
                  variant="secondary"
                  disabled={busy}
                  onClick={() => setDetailMember(item.member_id)}
                >
                  상세 보기
                </Button>
                {item.status === "ACTIVE" && item.account_type !== "HOUSEHOLD" && (
                  <>
                    <Button
                      variant="secondary"
                      disabled={busy || !canEditStaff(caps,item,"role")}
                      onClick={() => open({ type: "role", item }, item.role)}
                    >
                      역할 변경
                    </Button>
                    <Button
                      variant="danger"
                      disabled={
                        busy || !canEditStaff(caps,item,"remove") || String(item.member_id) === String(user.id)
                      }
                      onClick={() => open({ type: "remove", item })}
                    >
                      비활성화
                    </Button>
                  </>
                )}
              </div>
            </div>
          ))}
          <Pager data={members} busy={busy} />
        </Card>}
      </div>
      {caps.read && detailMember != null && (
        <MemberDetailModal
          key={`${orgId}:${detailMember}`}
          orgId={orgId}
          memberId={detailMember}
          onClose={() => setDetailMember(null)}
        />
      )}
      <Modal open={!!action && allowedAction(action)} title={title} onClose={close}>
        {action && (
          <form className="grid gap-4" onSubmit={confirm}>
            {action.type === "invite" &&
              (invitation ? (
                <>
                  <Alert tone="success">
                    초대 코드가 생성되었습니다. 지정된 이메일의 회원에게
                    안전하게 전달하세요. 유효기간 24시간이며 자동 이메일은
                    발송되지 않습니다.
                  </Alert>
                  <Field
                    label="초대 코드"
                    value={invitation.token || ""}
                    readOnly
                  />
                  <Button
                    variant="secondary"
                    onClick={() => {
                      navigator.clipboard
                        ?.writeText(invitation.token)
                        .then(() => setNotice("초대 코드를 복사했습니다."))
                        .catch(() => setError("직접 선택하여 복사해 주세요."));
                    }}
                  >
                    복사
                  </Button>
                  {notice && <Alert tone="success">{notice}</Alert>}
                </>
              ) : (
                <>
                  <Field
                    label="초대 이메일"
                    type="email"
                    maxLength={255}
                    required
                    value={email}
                    onChange={(e) => setEmail(e.target.value)}
                  />
                  <Field
                    label="역할"
                    as="select"
                    value={role}
                    onChange={(e) => setRole(e.target.value)}
                  >
                    {inviteRoles.map((r) => <option key={r} value={r}>{ROLE_LABELS[r]}</option>)}
                  </Field>
                </>
              ))}
            {action.type === "role" && (
              <>
                <p>{action.item.display_name}</p>
                <Field
                  label="새 역할"
                  as="select"
                  value={role}
                  onChange={(e) => setRole(e.target.value)}
                >
                  {personalRoles.map((r) => (
                    <option key={r} value={r}>
                      {ROLE_LABELS[r]}
                    </option>
                  ))}
                </Field>
                <Alert>
                  역할 변경 시 기존 업무 접근 권한이 회수되며 재로그인이
                  필요합니다.
                </Alert>
              </>
            )}
            {action.type === "remove" && (
              <Alert>
                해당 구성원의 조직 소속 및 관련 접근 권한을 회수합니다.
              </Alert>
            )}
            {action.type === "decision" && (
              <Alert>
                {action.approve
                  ? "승인 시 USER 역할을 부여합니다. 단지 권한은 별도 절차로 설정합니다."
                  : "가입 신청을 거절합니다."}
              </Alert>
            )}
            {error && <Alert tone="error">{error}</Alert>}
            <div className="flex justify-end gap-2">
              <Button variant="secondary" disabled={busy} onClick={close}>
                {invitation ? "닫기" : "취소"}
              </Button>
              {!invitation && (
                <Button
                  type="submit"
                  disabled={
                    busy || String(action.organizationId) !== String(orgId) ||
                    (action.type === "invite" && !inviteRoles.includes(role)) ||
                    (action.type === "role" && (!personalRoles.includes(role) || role === action.item.role))
                  }
                >
                  {busy ? "처리 중…" : "확인"}
                </Button>
              )}
            </div>
          </form>
        )}
      </Modal>
    </>
  );
}
