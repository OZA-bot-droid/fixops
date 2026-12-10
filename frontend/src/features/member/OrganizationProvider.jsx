import { useAdminPermissions } from "./useAdminPermissions";
import { createContext, useContext, useState, useEffect } from "react";
import { isHousehold, householdScope } from "./onboardingPolicy";
import { useAuth } from "./AuthProvider";
import api, { unwrap } from "../../api/client";
import { explainError } from "../../api/errors";
import { validId, readPreference, writePreference, resolveSelection, resolveRefreshingComplex } from "./scopePreference.mjs";

const Context = createContext(null);
const roles = new Set(["ADMIN", "TECHNICIAN", "USER"]);

function ComplexScope({ active, userId, children, ...organization }) {
  const adminPermissions = useAdminPermissions(active);
  const orgId = active?.organizationId;
  const building = active?.organizationKind === "BUILDING";
  const [result, setResult] = useState({ items: [], loading: true, error: "" });
  const [selected, setSelected] = useState(() => readPreference(userId, "complex", orgId));
  const [revision, setRevision] = useState(0);
  useEffect(() => {
    if (!building || orgId == null) return;
    const controller = new AbortController();
    setResult(previous => ({ ...previous, loading: true, error: "" }));
    api.get(`/organizations/${orgId}/complexes/mine`, { signal: controller.signal })
      .then(unwrap)
      .then(items => {
        if (controller.signal.aborted) return;
        if (!Array.isArray(items)) throw new Error("INVALID_RESPONSE");
        const next = items.filter(c => validId(c?.id));
        setResult({ items: next, loading: false, error: "" });
      })
      .catch(e => {
        if (!controller.signal.aborted) setResult({ items: [], loading: false, error: explainError(e) || "단지 조회 실패" });
      });
    return () => controller.abort();
  }, [building, orgId, revision]);
  const ready = building && !result.loading && !result.error;
  const complexes = building ? result.items : [];
  const complex = building ? resolveRefreshingComplex(selected, result) : null;
  useEffect(() => {
    if (!ready) return;
    if (selected && !complex) {
      // A successful authoritative response removed this scope; never silently switch.
      setSelected("");
      writePreference(userId, "complex", orgId, "");
    } else if (selected == null && complex) {
      setSelected(String(complex.id));
      writePreference(userId, "complex", orgId, complex.id);
    }
  }, [ready, selected, complex, userId, orgId]);
  function selectComplex(id) {
    const value = String(id ?? "");
    if (!ready || (value && !complexes.some(c => String(c.id) === value))) return false;
    setSelected(value);
    writePreference(userId, "complex", orgId, value);
    return true;
  }
  return <Context.Provider value={{ ...organization, ...adminPermissions,
    activeOrganizationKind: active?.organizationKind ?? null,
    activeOrganizationName: active?.organizationName ?? null,
    complexes, activeComplexId: complex?.id ?? null,
    complexesLoading: building && result.loading,
    complexesError: building ? result.error : "",
    selectComplex,
    reloadComplexes: () => {
      if (!building || result.loading) return;
      setResult(previous => ({ ...previous, loading: true, error: "" }));
      setRevision(v => v + 1);
    },
  }}>{children}</Context.Provider>;
}

function OrganizationScope({ user, userId, children }) {
  const memberships = (Array.isArray(user?.memberships) ? user.memberships : [])
    .filter(m => validId(m?.organizationId) && validId(m?.membershipId) && roles.has(m.role)
      && (m.status == null || m.status === "ACTIVE") && (m.organizationStatus == null || m.organizationStatus === "ACTIVE"));
  if (isHousehold(user)) {
    const h = householdScope(user);
    const active = h && memberships.length === 1 && String(memberships[0].organizationId) === String(h.organizationId) ? memberships[0] : null;
    const fixed = active ? h : null;
    return <Context.Provider value={{ memberships: active ? [active] : [], activeOrganizationId: active?.organizationId ?? null,
      activeMembershipId: active?.membershipId ?? null, activeRole: active?.role ?? null,
      activeOrganizationKind: active?.organizationKind ?? null, activeOrganizationName: active?.organizationName ?? null,
      complexes: fixed ? [{id:fixed.complexId, name:fixed.complexName?.trim() || "소속 단지"}] : [],
      activeComplexId: fixed?.complexId ?? null, activeLocationId: fixed?.locationId ?? null,
      complexesLoading:false, complexesError:fixed ? "" : "세대 권한을 확인할 수 없습니다.",
      adminKind:null,adminPermissions:[],adminPermissionsLoading:false,adminPermissionsError:"",hasAdminPermission:()=>false,reloadAdminPermissions:()=>{},
      scopeFixed:true, selectOrganization:()=>false, selectComplex:()=>false, reloadComplexes:()=>{} }}>{children}</Context.Provider>;
  }
  // A single active organization is authoritative; inconsistent scopes fail closed.
  const active = memberships.length === 1 ? memberships[0] : null;
  function selectOrganization(id) {
    return active != null && String(id) === String(active.organizationId);
  }
  return <ComplexScope key={`${active?.organizationId ?? "none"}:${active?.membershipId ?? "none"}:${active?.role ?? "none"}:${active?.organizationKind ?? "none"}`}
    userId={userId} active={active} memberships={memberships} activeOrganizationId={active?.organizationId ?? null}
    activeMembershipId={active?.membershipId ?? null} activeRole={active?.role ?? null}
    selectOrganization={selectOrganization}>{children}</ComplexScope>;
}
export function OrganizationProvider({ children }) {
  const { user, loggedIn } = useAuth();
  const authenticated = loggedIn && validId(user?.id);
  return <OrganizationScope key={authenticated ? `member:${user.id}:${user.accountType ?? "PERSONAL"}:${user.occupancyVersion ?? "none"}` : "anonymous"} user={authenticated ? user : null} userId={authenticated ? user.id : null}>{children}</OrganizationScope>;
}
export function useOrganization() {
  const value = useContext(Context);
  if (!value) throw new Error("OrganizationProvider required");
  return value;
}
