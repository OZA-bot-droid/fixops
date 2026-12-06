import { createContext, useContext, useState, useEffect } from "react";
import { useAuth } from "./AuthProvider";
import api, { unwrap } from "../../api/client";
import { explainError } from "../../api/errors";
import { validId, readPreference, writePreference, resolveSelection } from "./scopePreference.mjs";

const Context = createContext(null);
const roles = new Set(["ADMIN", "TECHNICIAN", "USER"]);

function ComplexScope({ active, userId, children, ...organization }) {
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
  const complex = ready ? resolveSelection(selected, complexes) : null;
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
  return <Context.Provider value={{ ...organization,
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
  const [selectedId, setSelectedId] = useState(() => readPreference(userId, "organization"));
  const memberships = (Array.isArray(user?.memberships) ? user.memberships : [])
    .filter(m => validId(m?.organizationId) && validId(m?.membershipId) && roles.has(m.role)
      && (m.status == null || m.status === "ACTIVE") && (m.organizationStatus == null || m.organizationStatus === "ACTIVE"));
  const active = resolveSelection(selectedId, memberships, "organizationId");
  const known = Array.isArray(user?.memberships);
  useEffect(() => {
    if (!validId(userId) || !known) return;
    if (selectedId && !active) {
      setSelectedId("");
      writePreference(userId, "organization", null, "");
    } else if (selectedId == null && active) {
      setSelectedId(String(active.organizationId));
      writePreference(userId, "organization", null, active.organizationId);
    }
  }, [userId, known, selectedId, active]);
  function selectOrganization(id) {
    const value = String(id ?? "");
    if (!validId(userId) || (value && !memberships.some(m => String(m.organizationId) === value))) return false;
    setSelectedId(value);
    writePreference(userId, "organization", null, value);
    return true;
  }
  return <ComplexScope key={`${active?.organizationId ?? "none"}:${active?.membershipId ?? "none"}:${active?.role ?? "none"}:${active?.organizationKind ?? "none"}`}
    userId={userId} active={active} memberships={memberships} activeOrganizationId={active?.organizationId ?? null}
    activeMembershipId={active?.membershipId ?? null} activeRole={active?.role ?? null}
    selectOrganization={selectOrganization}>{children}</ComplexScope>;
}
export function OrganizationProvider({ children }) {
  const { user, loggedIn } = useAuth();
  const authenticated = loggedIn && validId(user?.id);
  return <OrganizationScope key={authenticated ? `member:${user.id}` : "anonymous"} user={authenticated ? user : null} userId={authenticated ? user.id : null}>{children}</OrganizationScope>;
}
export function useOrganization() {
  const value = useContext(Context);
  if (!value) throw new Error("OrganizationProvider required");
  return value;
}
