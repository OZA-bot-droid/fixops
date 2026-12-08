import api, { unwrap } from "./client";
import { getGeneration } from "./authSession";

// One bounded wait. v6.6 owns the loop, backoff, scope cancellation and REST reconciliation.
export async function waitForNotificationChange(signal) {
  const generation = getGeneration();
  const response = await api.get("/members/me/notifications/wait", {
    signal,
    timeout: 30000,
  });
  if (signal?.aborted || generation !== getGeneration()) {
    throw new Error("AUTH_STATE_CHANGED");
  }
  const result = unwrap(response);
  if (typeof result?.changed !== "boolean") throw new Error("INVALID_RESPONSE");
  return result.changed;
}
