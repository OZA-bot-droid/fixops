import { createContext, useContext, useEffect, useState } from "react";
import { useLocation } from "react-router-dom";
import { useAuth } from "./AuthProvider";
import { myOrgs } from "./memberApi";
import {
  verifiedRoles,
  isHousehold,
  eligibleBuildingOrganizations,
} from "./onboardingPolicy";
import { explainError } from "../../api/errors";
const Context = createContext(null);
export function OnboardingAccessProvider({ children }) {
  const { user } = useAuth();
  const { pathname, search } = useLocation();
  const [revision, setRevision] = useState(0),
    [result, setResult] = useState(null);
  const scopeKey =
    !isHousehold(user) && verifiedRoles(user) !== null && user?.id != null
      ? JSON.stringify([
          user.id,
          user.accountType ?? "PERSONAL",
          user.emailVerified,
          user.platformAdmin,
          user.memberships,
        ])
      : null;
  const key = scopeKey
    ? JSON.stringify([scopeKey, pathname, search, revision])
    : null;
  useEffect(() => {
    if (!key) return;
    const controller = new AbortController();
    myOrgs(controller.signal)
      .then((items) => {
        if (controller.signal.aborted) return;
        if (!Array.isArray(items)) throw new Error("INVALID_RESPONSE");
        setResult({ scopeKey, items, error: "" });
      })
      .catch((e) => {
        if (!controller.signal.aborted)
          setResult({ scopeKey, items: [], error: explainError(e) });
      });
    return () => controller.abort();
  }, [key, scopeKey]);
  // Route changes refresh applications without clearing the current scope.
  const current = scopeKey && result?.scopeKey === scopeKey ? result : null;
  const applications = current?.items ?? [];
  return (
    <Context.Provider
      value={{
        applications,
        eligible: eligibleBuildingOrganizations(user, applications),
        loading: Boolean(key && !current),
        error: current?.error ?? "",
        reload: () => setRevision((v) => v + 1),
      }}
    >
      {children}
    </Context.Provider>
  );
}
export function useOnboardingAccess() {
  const ctx = useContext(Context);
  if (!ctx) throw new Error("OnboardingAccessProvider required");
  return ctx;
}
