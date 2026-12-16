export const REVIEW_TYPES = Object.freeze({ organization: "ORGANIZATION", complex: "COMPLEX" });
const statuses = new Set(["ACTIVE", "REJECTED", "UNKNOWN"]);
const sources = new Set(["CAPTURED", "LEGACY", "LEGACY_ENDED"]);
const decimalId = value => typeof value === "string" && /^[1-9][0-9]{0,18}$/.test(value) && BigInt(value) <= 9223372036854775807n;
const nullableString = value => value === null || typeof value === "string";
const date = value => (typeof value === "string" || (typeof value === "number" && Number.isFinite(value))) && Number.isFinite(new Date(value).getTime());
export function validateReviewPage(value, type, page, size) {
  const expected = REVIEW_TYPES[type];
  const fail = () => { throw new Error("INVALID_RESPONSE"); };
  if (!expected || !value || value.page !== page || value.size !== size ||
      !Array.isArray(value.items) || value.items.length > size || typeof value.hasNext !== "boolean" ||
      (value.hasNext && value.items.length !== size)) fail();
  const seen = new Set();
  for (const row of value.items) {
    if (!row || !decimalId(row.id) || seen.has(row.id) || row.review_type !== expected ||
        !statuses.has(row.review_result) || !sources.has(row.source) ||
        typeof row.organization_name !== "string" || !["BUILDING", "FACTORY"].includes(row.organization_kind) ||
        !nullableString(row.applicant_name) || !nullableString(row.reviewer_name) ||
        !nullableString(row.review_reason) || !nullableString(row.road_address) || !nullableString(row.kapt_code) ||
        !date(row.requested_at) || !date(row.event_at) || !(row.reviewed_at === null || date(row.reviewed_at)) ||
        !(row.address_collision_confirmed === null || typeof row.address_collision_confirmed === "boolean") ||
        (expected === "COMPLEX" ? typeof row.complex_name !== "string" : row.complex_name !== null) ||
        (row.source === "LEGACY_ENDED" && (expected !== "COMPLEX" || row.review_result !== "UNKNOWN" || row.reviewed_at !== null || row.reviewer_name !== null || row.review_reason !== null)) ||
        (row.source !== "LEGACY_ENDED" && row.review_result === "UNKNOWN")) fail();
    seen.add(row.id);
  }
  return value;
}
export function reviewResultLabel(value) {
  return ({ ACTIVE: "승인", REJECTED: "반려", UNKNOWN: "최초 심사 확인 불가" })[value] ?? "확인 불가";
}
export function reviewSourceLabel(value) {
  return ({ CAPTURED: "심사 시점 기록", LEGACY: "기존 저장 정보", LEGACY_ENDED: "종료된 기존 기록" })[value] ?? "확인 불가";
}
export function reviewDate(value) {
  return date(value) ? new Date(value).toLocaleString("ko-KR", {timeZone:"Asia/Seoul"}) : "—";
}
