import { useEffect, useState } from "react";
import { loadMemberDetail } from "./adminQueryApi";
import { explainError } from "../../api/errors";
import { Alert, Button, Modal, StatusBadge } from "../../components/ui";
const roles = {
  ADMIN: "관리자",
  TECHNICIAN: "기술자",
  USER: "일반 사용자",
};
const date = (v) =>
  v ? new Date(v).toLocaleString("ko-KR", { timeZone: "Asia/Seoul" }) : "—";
export default function MemberDetailModal({ orgId, memberId, onClose }) {
  const [page, setPage] = useState(0);
  const [revision, setRevision] = useState(0);
  const [result, setResult] = useState({
    loading: true,
    error: "",
    data: null,
  });
  useEffect(() => {
    const controller = new AbortController();
    setResult({ loading: true, error: "", data: null });
    loadMemberDetail(orgId, memberId, page, controller.signal)
      .then((data) => {
        if (!controller.signal.aborted)
          setResult({ loading: false, error: "", data });
      })
      .catch((e) => {
        if (!controller.signal.aborted)
          setResult({ loading: false, error: explainError(e), data: null });
      });
    return () => controller.abort();
  }, [orgId, memberId, page, revision]);
  const data = result.data,
    m = data?.member;
  const household = m?.account_type === "HOUSEHOLD";
  return (
    <Modal
      open
      title="구성원 상세 정보"
      onClose={onClose}
      footer={
        <Button variant="secondary" onClick={onClose}>
          닫기
        </Button>
      }
    >
      <div className="grid max-h-[60vh] gap-4 overflow-y-auto pr-1">
        {result.loading && (
          <p role="status" className="text-sm text-fixops-muted">
            조회 중…
          </p>
        )}
        {result.error && (
          <>
            <Alert tone="error">{result.error}</Alert>
            <Button
              variant="secondary"
              onClick={() => setRevision((v) => v + 1)}
            >
              다시 조회
            </Button>
          </>
        )}
        {m && (
          <>
            <dl className="grid gap-4 rounded-xl border border-fixops-border p-4 sm:grid-cols-2">
              {[
                ["이름", m.display_name],
                ["계정 유형", household ? "세대 계정" : "개인 계정"],
                ["이메일", household ? "해당 없음" : m.email],
                ["역할", household ? "세대 사용자" : roles[m.role] || m.role],
                ["소속 상태", <StatusBadge status={m.status} />],
                ["이메일 인증", household ? "대상 아님" : m.email_verified ? "인증 완료" : "미인증"],
                ["소속 레코드 생성일 (KST)", date(m.membership_created_at)],
              ].map(([label, value]) => (
                <div key={label} className="min-w-0">
                  <dt className="text-xs text-fixops-muted">{label}</dt>
                  <dd className="mt-1 break-all text-sm font-semibold">
                    {value}
                  </dd>
                </div>
              ))}
            </dl>
            <Alert>
              현재 관리 권한이 있는 단지의 업무 접근 권한 및 활성 세대 정보만
              표시합니다. 세대 계정의 발급과 퇴거는 세대 계정 관리에서 처리하세요.
            </Alert>
            {!household && <section className="grid gap-2">
              <h3 className="font-bold">단지 접근 권한</h3>
              {!data.complexes.items.length && (
                <p className="text-sm text-fixops-muted">
                  이 페이지에 표시할 권한이 없습니다.
                </p>
              )}
              {data.complexes.items.map((c) => (
                <div
                  key={c.complex_id}
                  className="flex flex-wrap items-center justify-between gap-2 border-t border-fixops-border py-3"
                >
                  <div>
                    <p className="text-sm font-semibold">{c.display_name}</p>
                    <p className="text-xs text-fixops-muted">
                      {roles[c.access_scope] || c.access_scope}
                    </p>
                  </div>
                  <StatusBadge status={c.status} />
                </div>
              ))}
            </section>}
            {household && <section className="grid gap-2">
              <h3 className="font-bold">현재 활성 세대</h3>
              {!data.residentUnits.items.length && (
                <p className="text-sm text-fixops-muted">
                  활성화된 세대 정보가 없습니다.
                </p>
              )}
              {data.residentUnits.items.map((u) => (
                <div
                  key={u.id}
                  className="flex flex-wrap items-center justify-between gap-2 border-t border-fixops-border py-3"
                >
                  <div>
                    <p className="text-sm font-semibold">{u.display_name}</p>
                    <p className="text-xs text-fixops-muted">
                      {u.building_no} / {u.unit_no}
                    </p>
                  </div>
                  <StatusBadge status={u.status} />
                </div>
              ))}
            </section>}
            <div className="flex items-center justify-between gap-2">
              <Button
                variant="secondary"
                disabled={page === 0}
                onClick={() => setPage((p) => p - 1)}
              >
                이전
              </Button>
              <span className="text-sm">{page + 1} 페이지</span>
              <Button
                variant="secondary"
                disabled={
                  !data.complexes.hasNext && !data.residentUnits.hasNext
                }
                onClick={() => setPage((p) => p + 1)}
              >
                다음
              </Button>
            </div>
          </>
        )}
      </div>
    </Modal>
  );
}
