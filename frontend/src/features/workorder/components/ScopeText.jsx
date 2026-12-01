export function ScopeText({ scope, orgName, complexName }) {
  return (
    <p className="text-sm text-fixops-muted">
      {orgName || "조직명 확인 불가"} ·{" "}
      {scope.complexId == null
        ? "공장 (단지 없음)"
        : complexName || "단지명 확인 불가"}
    </p>
  );
}
