import api, { unwrap } from "../../api/client";

import {
  authHttp,
  signIn,
  signOut,
  refreshAuth,
  getGeneration,
  getSnapshot,
  acceptProfileName,
} from "../../api/authSession";

// ======================================================
// Authentication
// ======================================================

export const signup = async (data) =>
  unwrap(await authHttp.post("/members/signup", data));

// 로그인은 인증 세션 모듈을 통해 실행한다.
export const login = ({ email, loginId, password }) => signIn({ email, loginId }, password);

// Refresh Token은 authSession에서 직접 관리한다.
// 다른 화면에서 임의의 토큰을 전달하지 않는다.
export const refresh = () => refreshAuth();

// 단일 세션 로그아웃
export const logout = () => signOut(false);

// 전체 세션 로그아웃
export const logoutAll = () => signOut(true);

// ======================================================
// Member
// ======================================================

export const me = async () => unwrap(await api.get("/members/me"));
export const updateProfile = async (name) => {
  const generation = getGeneration();
  const memberId = getSnapshot().user?.id;
  const member = unwrap(await api.patch("/members/me", { name }));
  acceptProfileName(member, generation, memberId);
  return member;
};

// ======================================================
// Organization
// ======================================================

export const applyOrg = async (data) =>
  unwrap(await api.post("/organizations", data));

export const myOrgs = async (signal) =>
  unwrap(await api.get("/organizations/mine", { signal }));

// ======================================================
// Platform Admin
// ======================================================

export const pendingOrgs = async () =>
  unwrap(await api.get("/platform/organizations/pending"));

export const decideOrg = async (id, approve, reason) =>
  unwrap(
    await api.patch(`/platform/organizations/${id}/decision`, {
      approve,
      reason,
    }),
  );

export const requestEmailVerification = async () =>
  unwrap(await api.post("/members/email-verification/request"));
export const verifyEmail = async (challengeId, code) =>
  unwrap(
    await api.post("/members/email-verification/verify", { challengeId, code }),
  );

export const myOnboardingInvitations = async () =>
  unwrap(await api.get("/organizations/onboarding-invitations/mine"));
export const acceptOnboardingInvitation = async (id) =>
  unwrap(await api.post(`/organizations/onboarding-invitations/${id}/accept`));
export const listOnboardingInvitations = async (page = 0) =>
  unwrap(
    await api.get("/platform/organizations/onboarding-invitations", {
      params: { page, size: 20 },
    }),
  );
export const issueOnboardingInvitation = async (data) =>
  unwrap(
    await api.post("/platform/organizations/onboarding-invitations", data),
  );
export const revokeOnboardingInvitation = async (id) =>
  unwrap(
    await api.patch(
      `/platform/organizations/onboarding-invitations/${id}/revoke`,
    ),
  );
