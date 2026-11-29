import { get, post, patch } from './http';

const W = '/work-orders';
export const orders = {
    list: (mine, params, signal) => get(mine ? `${W}/my` : W, params, signal),
    detail: (id, signal) => get(`${W}/${id}`, undefined, signal),
    create: body => post(W, body),
    assign: (id, body) => patch(`${W}/${id}/assignment`, body),
    status: (id, body) => patch(`${W}/${id}/status`, body),
    history: (id, signal) => get(`${W}/${id}/history`, undefined, signal),
    assignments: (id, signal) => get(`${W}/${id}/assignment-history`, undefined, signal),
    schedules: (id, signal) => get(`${W}/${id}/schedules`, undefined, signal),
};
