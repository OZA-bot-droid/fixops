import api, { unwrap } from "../../api/client";

export const searchOrganizations = async (
  q = "",
  page = 0,
  size = 20,
  signal,
) =>
  unwrap(
    await api.get("/organizations", { params: { q, page, size }, signal }),
  );
// Deprecated: direct applications are disabled by the server; retained for compatibility.
export const requestJoin = async (id) =>
  unwrap(await api.post(`/organizations/${id}/join-requests`));
export const myJoinRequests = async (id, page = 0, size = 20, signal) =>
  unwrap(
    await api.get(`/organizations/${id}/join-requests/mine`, {
      params: { page, size },
      signal,
    }),
  );
export const pendingJoinRequests = async (id, page = 0, size = 20, signal) =>
  unwrap(
    await api.get(`/organizations/${id}/join-requests`, {
      params: { page, size },
      signal,
    }),
  );
// Legacy requests may only be rejected. Keep the old wrapper for compatibility.
export const rejectLegacyJoinRequest = async (id, requestId) =>
  unwrap(await api.patch(`/organizations/${id}/join-requests/${requestId}/decision`, { approve: false }));
export const decideJoinRequest = async (id, requestId, approve) =>
  unwrap(
    await api.patch(
      `/organizations/${id}/join-requests/${requestId}/decision`,
      { approve },
    ),
  );
export const inviteMember = async (id, email, role) =>
  unwrap(await api.post(`/organizations/${id}/invitations`, { email, role }));
export const acceptInvitation = async (token) =>
  unwrap(await api.post("/invitations/accept", { token }));
export const changeMemberRole = async (id, memberId, role) =>
  unwrap(
    await api.patch(`/organizations/${id}/members/${memberId}/role`, { role }),
  );
export const deactivateMember = async (id, memberId) =>
  unwrap(await api.delete(`/organizations/${id}/members/${memberId}`));
export const leaveOrganization = async (id) =>
  unwrap(await api.delete(`/organizations/${id}/members/me`));

export const listMembers = async (
  id,
  page = 0,
  size = 20,
  signal,
  filters = {},
) =>
  unwrap(
    await api.get(`/organizations/${id}/members`, {
      params: {
        page,
        size,
        q: filters.q || "",
        role: filters.role || "",
        status: filters.status || "ACTIVE",
      },
      signal,
    }),
  );

export const listAdminInvitations=async(org,page,signal,view="current")=>unwrap(await api.get(`/organizations/${org}/admin-invitations`,{params:{page,size:20,view},signal}));
export const issueAdminInvitation=async(org,email,complexIds)=>unwrap(await api.post(`/organizations/${org}/invitations`,{email,role:"ADMIN",complexIds}));
export const revokeAdminInvitation=async(org,id)=>unwrap(await api.patch(`/organizations/${org}/admin-invitations/${id}/revoke`));
export const adminCatalog=async(org,signal)=>unwrap(await api.get(`/organizations/${org}/admin-permission-catalog`,{signal}));
export const adminInvitationPermissions=async(org,id,signal)=>unwrap(await api.get(`/organizations/${org}/admin-invitations/${id}/permissions`,{signal}));
export const replaceAdminScope=async(org,id,expectedScopeVersion,complexIds)=>unwrap(await api.patch(`/organizations/${org}/admin-invitations/${id}/scope`,{expectedScopeVersion,complexIds}));
export const replaceAdminPermissions=async(org,id,expectedScopeVersion,selections)=>unwrap(await api.patch(`/organizations/${org}/admin-invitations/${id}/permissions`,{expectedScopeVersion,selections}));

export const adminLifecycleStatus=async(org,signal)=>unwrap(await api.get(`/organizations/${org}/admin-lifecycle`,{signal}));
export const activateAdmin=async(org,id,expectedScopeVersion)=>unwrap(await api.post(`/organizations/${org}/admin-lifecycle/invitations/${id}/activate`,{expectedScopeVersion}));
export const activeAdminState=async(org,target)=>unwrap(await api.get(`/organizations/${org}/admin-lifecycle/${target}`));
export const replaceActiveAdmin=async(org,target,expected,complexIds,selections)=>api.patch(`/organizations/${org}/admin-lifecycle/${target}/permissions`,{expected,complexIds,selections});
export const revokeActiveAdmin=async(org,target,expected)=>api.post(`/organizations/${org}/admin-lifecycle/${target}/revoke`,expected);
