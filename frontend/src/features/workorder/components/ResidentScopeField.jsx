import { useState } from "react";
import { Alert, Button, Card, Field } from "../../../components/ui";
import { positive } from "../utils/ids";

// 임시 통합: Member가 승인 세대 locationId 조회 API를 제공하면 선택형 UI로 교체한다.
export function ResidentScopeField({ value, onChange }) {
  const [draft, setDraft] = useState(value == null ? "" : String(value));
  const [error, setError] = useState("");
  function apply(e) {
    e.preventDefault();
    try {
      onChange(positive(draft));
      setError("");
    } catch (e) {
      setError(e.message);
    }
  }
  return (
    <Card className="mb-4 grid gap-3 p-4">
      <Alert>
        임시 통합용: Member에서 승인된 본인 세대의 실제 장소 ID를 입력하세요.
        동·호수나 회원 ID가 아닙니다. 접근 권한은 서버가 검증합니다.
      </Alert>
      <form className="flex flex-wrap items-end gap-3" onSubmit={apply}>
        <Field
          label="세대 장소 ID"
          type="number"
          min="1"
          step="1"
          required
          value={draft}
          onChange={(e) => setDraft(e.target.value)}
        />
        <Button type="submit">조회 범위 적용</Button>
        <Button
          variant="secondary"
          onClick={() => {
            setDraft("");
            setError("");
            onChange(null);
          }}
        >
          초기화
        </Button>
      </form>
      {error && <Alert tone="error">{error}</Alert>}
      {value != null && (
        <p className="text-sm text-fixops-muted">
          현재 조회 범위: 장소 #{value}
        </p>
      )}
    </Card>
  );
}
