import api, { unwrap } from "../../../api/client.js";

const BASE = "/ai/booking-confirmations";
const config = (organizationId, signal) => ({
  headers: { "X-Organization-Id": organizationId },
  timeout: 120000,
  signal,
  retryAfterAuth: false,
});

export const bookingConfirmationApi = {
  status: (organizationId, signal) =>
    api.get(BASE + "/status", config(organizationId, signal)).then(unwrap),
  slots: (organizationId, body) =>
    api.post(BASE + "/slots", body, config(organizationId)).then(unwrap),
  prepare: (organizationId, body, signal) =>
    api.post(BASE + "/prepare", body, config(organizationId, signal)).then(unwrap),
  confirm: (organizationId, proposalId, complexId) =>
    api.post(BASE + "/" + encodeURIComponent(proposalId) + "/confirm",
      { complex_id: complexId, confirmed: true }, config(organizationId)).then(unwrap),
};
