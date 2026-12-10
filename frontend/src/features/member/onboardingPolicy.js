// Account-level access uses all active memberships; unknown claims fail closed.
const knownRoles = new Set(["ADMIN", "TECHNICIAN", "USER"]);
export const isHousehold = (user) => user?.accountType === "HOUSEHOLD";
const positiveId = value => /^[1-9][0-9]*$/.test(String(value ?? ""));
export function householdScope(user) {
  if (!isHousehold(user) || user.platformAdmin !== false ||
      !positiveId(user.occupancyVersion) || user.mustChangePassword !== false ||
      !Array.isArray(user.memberships) || user.memberships.length !== 1) return null;
  const m = user.memberships[0], h = user.householdScope;
  if (!m || m.role !== "USER" || m.organizationKind !== "BUILDING" ||
      !h || !positiveId(h.organizationId) || !positiveId(h.complexId) ||
      !positiveId(h.locationId) || String(m.organizationId) !== String(h.organizationId)) return null;
  return h;
}
export function verifiedRoles(user) {
  if (isHousehold(user)) return householdScope(user) ? ["USER"] : null;
  if (user?.accountType != null && user.accountType !== "PERSONAL") return null;
  if (
    !user ||
    user.platformAdmin !== false ||
    user.emailVerified !== true ||
    !Array.isArray(user.memberships) ||
    user.memberships.some((m) => !m || !knownRoles.has(m.role))
  )
    return null;
  return user.memberships.map((m) => m.role);
}
export function canApplyOrganization(user) {
  if (isHousehold(user)) return false;
  const roles = verifiedRoles(user);
  return roles !== null && roles.length === 0;
}
export function canJoinOrganization(user) {
  return !isHousehold(user) && verifiedRoles(user)?.length === 0;
}
export function eligibleBuildingOrganizations(user, applications = []) {
  const result = new Map();
  if (isHousehold(user) || verifiedRoles(user) === null) return result;
  for (const m of user.memberships) {
    if (
      m.role === "ADMIN" &&
      m.organizationKind === "BUILDING" &&
      m.organizationId != null
    )
      result.set(String(m.organizationId), {
        id: m.organizationId,
        name: m.organizationName || "조직 #" + m.organizationId,
        status: "ACTIVE",
      });
  }
  for (const o of Array.isArray(applications) ? applications : []) {
    if (
      o?.kind === "BUILDING" &&
      o.status === "PENDING_APPROVAL" &&
      o.id != null &&
      o.applicantId != null &&
      user.id != null &&
      String(o.applicantId) === String(user.id) &&
      !result.has(String(o.id))
    )
      result.set(String(o.id), o);
  }
  return result;
}
export function canUseOrganizationFeature(
  user,
  scope,
  { roles, buildingOnly = false } = {},
) {
  if (verifiedRoles(user) === null || scope?.activeOrganizationId == null)
    return false;
  if (isHousehold(user)) {
    const h = householdScope(user);
    return Boolean(h && scope.activeRole === "USER" && scope.activeOrganizationKind === "BUILDING" &&
      String(scope.activeOrganizationId) === String(h.organizationId) &&
      String(scope.activeComplexId) === String(h.complexId) && (!roles || roles.includes("USER")));
  }
  const m = user.memberships.find(
    (m) =>
      String(m.organizationId) === String(scope.activeOrganizationId) &&
      m.role === scope.activeRole &&
      m.organizationKind === scope.activeOrganizationKind,
  );
  return Boolean(
    m &&
    !(m.organizationKind === "BUILDING" && m.role === "USER") &&
    (!roles || roles.includes(m.role)) &&
    (!buildingOnly || m.organizationKind === "BUILDING"),
  );
}
export function canSeeNavigation(user, item, scope, applications) {
  if (isHousehold(user) && !["/member","/workorder","/booking"].includes(item.url)) return false;
  if (item.url === "/member") return Boolean(user);
  if (item.onboarding) return canApplyOrganization(user);
  if (item.join) return canJoinOrganization(user);
  if (item.resident || item.url?.startsWith("/residents/")) return false;
  if (item.buildingManagement)
    return eligibleBuildingOrganizations(user, applications).size > 0;
  return canUseOrganizationFeature(user, scope, item);
}

const targets = Object.freeze({
  member: "/organizations/join",
  organization: "/organizations/apply",
  invitation: "/organizations/apply",
});
export function onboardingIntent(search) {
  const value = new URLSearchParams(search).get("onboarding");
  return Object.hasOwn(targets, value) ? value : "";
}
export function onboardingQuery(intent) {
  return Object.hasOwn(targets, intent) ? "?onboarding=" + intent : "";
}
// Only known onboarding routes may survive an authentication redirect.
export function onboardingIntentForLocation(pathname, search = "") {
  const path = pathname.replace(/\/+$/, "") || "/";
  if (path === "/organizations/join") return "member";
  if (path === "/organizations/apply") return onboardingIntent(search) === "invitation" ? "invitation" : "organization";
  if (path === "/email-verification") return onboardingIntent(search);
  return "";
}
export function onboardingDestination(user, intent) {
  if (!user || isHousehold(user) || user.platformAdmin === true) return "/member";
  if (user.accountType != null && user.accountType !== "PERSONAL") return "/member";
  if (!Object.hasOwn(targets, intent)) return "/member";
  if (user.emailVerified !== true)
    return "/email-verification" + onboardingQuery(intent);
  if (!canJoinOrganization(user)) return "/member";
  return targets[intent];
}
