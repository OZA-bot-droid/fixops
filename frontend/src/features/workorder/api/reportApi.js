import api, { unwrap } from "../../../api/client";
import { get, post, patch } from "./http";

const R = "/work-orders/report";

export const reports = {
  list: (mine, params, signal) => get(mine ? `${R}/my` : R, params, signal),
  detail: (mine, id, signal) =>
    get(`${R}${mine ? "/my" : ""}/${id}`, undefined, signal),
  create: (body) => post(`${R}/create`, body),
  update: (id, body) => patch(`${R}/${id}`, body),
  cancel: (id) => api.delete(`${R}/${id}`).then(unwrap),
  reject: (id, body) => patch(`${R}/${id}/reject`, body),
  context: (id, signal) =>
    get(`${R}/my/${id}/booking-context`, undefined, signal),

  // 본인 신고의 예약 이력 페이지 조회
  bookingHistory: (id, params, signal) =>
    get(`${R}/my/${id}/booking-history`, params, signal),
};
