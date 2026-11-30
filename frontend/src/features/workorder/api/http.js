import api, { unwrap } from "../../../api/client";

export const get = (path, params, signal) =>
  api.get(path, { params, signal }).then(unwrap);
export const post = (path, body) => api.post(path, body).then(unwrap);
export const patch = (path, body) => api.patch(path, body).then(unwrap);
export function bookingPost(path, body, key) {
  if (!key) throw new Error("Idempotency-Key required");
  return api
    .post(path, body, {
      headers: { "Idempotency-Key": key },
      retryAfterAuth: true,
    })
    .then(unwrap);
}
