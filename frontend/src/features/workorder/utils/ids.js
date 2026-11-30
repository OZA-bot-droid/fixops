export const sameId = (a, b) =>
  a == null || b == null ? a == null && b == null : String(a) === String(b);
export const inScope = (row, scope) =>
  sameId(row.organizationId, scope.organizationId) &&
  sameId(row.complexId, scope.complexId);
export function positive(value, optional = false) {
  if (optional && (value === "" || value == null)) return null;
  const n = Number(value);
  if (!Number.isSafeInteger(n) || n <= 0)
    throw new Error("ID는 양의 안전한 정수여야 합니다.");
  return n;
}
