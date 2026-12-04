import api, { unwrap } from "../../api/client";
export const loadAuditLogs = async (orgId, params, signal) =>
  unwrap(
    await api.get(`/organizations/${orgId}/audit-logs`, { params, signal }),
  );
export const loadMemberDetail = async (orgId, memberId, page, signal) =>
  unwrap(
    await api.get(`/organizations/${orgId}/members/${memberId}/detail`, {
      params: { page, size: 20 },
      signal,
    }),
  );
