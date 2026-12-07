// Only a recognized application rejection is treated as a definitive rejection.
// Network failures, invalid response bodies and gateway/server errors may occur after commit.
const rejectionStatuses = new Set([400, 401, 403, 404, 405, 409, 410, 413, 415, 422, 429]);
export function mutationOutcomeUnknown(error) {
  const response = error?.response;
  const code = response?.data?.error?.code ?? response?.data?.code;
  return !(rejectionStatuses.has(response?.status) && typeof code === "string" && /^[A-Z][A-Z0-9_]+$/.test(code));
}
export function createOutcomeGate() {
  let blocked = false;
  return {
    isBlocked: () => blocked,
    markUnknown: () => { blocked = true; },
    acknowledge: () => { blocked = false; },
  };
}
