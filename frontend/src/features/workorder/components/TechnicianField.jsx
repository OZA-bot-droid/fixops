import { useState } from "react";
import { Button, Field } from "../../../components/ui";
import { listMembers } from "../../member/organizationApi";
import { listComplexMembers } from "../../member/complexApi";
import { useQuery } from "../hooks/useQuery";
import { sameId } from "../utils/ids";

export function TechnicianField({ scope, value, onChange, disabled }) {
  const [page, setPage] = useState(0);
  const building = scope.complexId != null;
  const q = useQuery(JSON.stringify([scope, page]), (s) =>
    building
      ? listComplexMembers(scope.organizationId, scope.complexId, page, 20, s)
      : listMembers(scope.organizationId, page, 20, s),
  );
  const rows = Array.isArray(q.data) ? q.data : [];
  const techs = rows.filter(
    (x) =>
      x.role === "TECHNICIAN" &&
      (building
        ? x.access_status === "ACTIVE" && x.access_scope === "TECHNICIAN"
        : x.status === "ACTIVE"),
  );
  function move(next) {
    onChange("");
    setPage(next);
  }
  return (
    <div className="grid gap-2">
      <Field
        label={building ? "단지 접근 권한이 있는 기술자" : "활성 조직 기술자"}
        as="select"
        searchable
        hint="현재 조회한 구성원 페이지 내에서 검색합니다."
        required
        value={techs.some((x) => sameId(x.member_id, value)) ? value : ""}
        disabled={disabled}
        onChange={(e) => onChange(e.target.value)}
      >
        <option value="">{q.loading ? "조회 중…" : "기술자 선택"}</option>
        {techs.map((x) => (
          <option value={x.member_id} key={x.member_id}>
            {x.display_name} (#{x.member_id})
          </option>
        ))}
      </Field>
      {!q.loading && !q.error && (
        <div className="flex gap-2">
          <Button
            variant="secondary"
            disabled={disabled || page === 0}
            onClick={() => move(page - 1)}
          >
            이전 구성원
          </Button>
          <Button
            variant="secondary"
            disabled={disabled || rows.length < 20}
            onClick={() => move(page + 1)}
          >
            다음 구성원
          </Button>
        </div>
      )}
      {!q.loading && !q.error && !techs.length && (
        <p className="text-xs text-fixops-muted">
          현재 페이지에 배정 후보가 없습니다. 다음 페이지가 있는지 확인하세요.
        </p>
      )}
      {q.error && (
        <>
          <p className="text-xs text-fixops-muted">
            구성원 목록 조회 불가: {q.error}
          </p>
          <Button
            type="button"
            variant="secondary"
            disabled={disabled || q.loading}
            onClick={() => {
              if (q.reload()) {
                onChange("");
              }
            }}
          >
            {q.loading ? "조회 중…" : "다시 조회"}
          </Button>
        </>
      )}
      <p className="text-xs text-fixops-muted">
        최종 배정 가능 여부는 WorkOrder 서버가 재검증해야 합니다.
      </p>
    </div>
  );
}
