export function ScopeText({ scope, orgName }) {
  return (
    <p className="text-sm text-fixops-muted">
      {orgName || `조직 #${scope.organizationId}`} ·{" "}
      {scope.complexId == null
        ? "공장 (단지 없음)"
        : `단지 #${scope.complexId}`}
    </p>
  );
}
