import { get, bookingPost } from "./http";

const B = "/schedules";
export const bookings = {
  list: (role, params, signal) =>
    get(
      `${B}${role === "TECHNICIAN" ? "/my" : role === "USER" ? "/requested-by-me" : ""}`,
      params,
      signal,
    ),
  detail: (id, signal) => get(`${B}/${id}`, undefined, signal),
  available: (params, signal) => get(`${B}/available`, params, signal),
  create: (body, key) => bookingPost(B, body, key),
  proposals: (id, signal) => get(`${B}/${id}/proposals`, undefined, signal),
  propose: (id, body, key) => bookingPost(`${B}/${id}/proposals`, body, key),
  accept: (id, proposalId, key) =>
    bookingPost(`${B}/${id}/proposals/${proposalId}/accept`, null, key),
  reject: (id, proposalId, body, key) =>
    bookingPost(`${B}/${id}/proposals/${proposalId}/reject`, body, key),
  cancel: (id, body, key) => bookingPost(`${B}/${id}/cancel`, body, key),
  complete: (id, key) => bookingPost(`${B}/${id}/complete`, null, key),
  closedDays: (params, signal) =>
    get(`${B}/calendar/closed-days`, params, signal),
};
