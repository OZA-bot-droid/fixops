// 탭별 복원 식별자만 저장한다. 인증 비밀값이나 메시지 본문은 저장하지 않는다.
const STORAGE_KEY = "fixops_ai_pending_stream";
const MAX_AGE_MS = 10 * 60_000;
const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

export function streamScope(auth, organizationId, complexId, role) {
  if (auth?.status !== "authenticated" || auth.user?.id == null ||
      (auth.user.accountType ?? "PERSONAL") !== "PERSONAL" ||
      !["ADMIN", "TECHNICIAN"].includes(role) || !(Number(organizationId) > 0)) return null;
  return JSON.stringify([String(auth.user.id), String(organizationId), String(complexId ?? ""), role]);
}

export function readPendingStream(scope, storage, now = Date.now()) {
  if (!scope) return null;
  try {
    const item = JSON.parse((storage ?? sessionStorage).getItem(STORAGE_KEY));
    if (!item || item.scope !== scope || !UUID.test(item.conversationId) ||
        !UUID.test(item.requestKey) || !Number.isFinite(item.savedAt) ||
        now < item.savedAt || now - item.savedAt > MAX_AGE_MS) return null;
    return { conversationId: item.conversationId, requestKey: item.requestKey };
  } catch {
    return null;
  }
}

export function savePendingStream(scope, item, storage, now = Date.now()) {
  if (!scope || !UUID.test(item.conversationId) || !UUID.test(item.requestKey)) return;
  try {
    (storage ?? sessionStorage).setItem(STORAGE_KEY, JSON.stringify({
      scope, conversationId: item.conversationId, requestKey: item.requestKey, savedAt: now,
    }));
  } catch {
    // 저장소 사용이 불가능해도 기존 SSE 요청은 계속 진행한다.
  }
}

export function clearPendingStream(scope, requestKey, storage) {
  if (!scope) return;
  try {
    const target = storage ?? sessionStorage;
    const item = JSON.parse(target.getItem(STORAGE_KEY));
    if (item?.scope === scope && (!requestKey || item.requestKey === requestKey)) {
      target.removeItem(STORAGE_KEY);
    }
  } catch {
    // Storage 오류가 채팅 자체를 막지 않는다.
  }
}
