import { useCallback, useEffect, useRef, useState } from "react";
import api, { unwrap } from "../../api/client";
import {
  validateAdminPermissions, hasAdminPermission, adminPermissionScopeKey,
  currentAdminPermissionState, beginAdminPermissionCheck,
  canRecheckAdminPermissions, sameAdminPermissions,
} from "./adminPermissionPolicy.mjs";

export function useAdminPermissions(active) {
  const key = adminPermissionScopeKey(active);
  const org = active?.organizationId, membership = active?.membershipId, kind = active?.organizationKind;
  const [state, setState] = useState({key:null,revision:0,snapshot:null,loading:false,error:"",revalidating:false});
  const requestRef = useRef(null);

  useEffect(() => {
    if (key === null) return;
    let disposed = false, running = false, last = null, controller;
    const check = async (background = false) => {
      if (disposed || running || (background && !canRecheckAdminPermissions(last, Date.now(), document.visibilityState))) return;
      running = true;
      last = Date.now();
      controller = new AbortController();
      const signal = controller.signal;
      setState(previous => beginAdminPermissionCheck(previous,key,0,background));
      try {
        const value = unwrap(await api.get(`/organizations/${org}/admin-permissions/mine`,{signal}));
        if (disposed || signal.aborted) return;
        const next = validateAdminPermissions(value,{organizationId:org,membershipId:membership,organizationKind:kind});
        setState(previous => ({
          key,revision:0,
          snapshot: previous.key===key && sameAdminPermissions(previous.snapshot,next) ? previous.snapshot : next,
          loading:false,error:"",revalidating:false,
        }));
      } catch {
        if (!disposed && !signal.aborted) setState({key,revision:0,snapshot:null,loading:false,error:"관리자 업무 권한을 확인할 수 없습니다.",revalidating:false});
      } finally {
        running = false;
      }
    };
    requestRef.current = {key,check};
    check();
    const onReturn = () => { if(document.visibilityState==="visible") check(true); };
    window.addEventListener("focus",onReturn);
    document.addEventListener("visibilitychange",onReturn);
    return () => {
      disposed = true;
      controller?.abort();
      if(requestRef.current?.check===check) requestRef.current=null;
      window.removeEventListener("focus",onReturn);
      document.removeEventListener("visibilitychange",onReturn);
    };
  },[key,org,membership,kind]);

  const reloadAdminPermissions = useCallback(() => {
    if(key!==null && requestRef.current?.key===key) requestRef.current.check(false);
  },[key]);
  const current = currentAdminPermissionState(state,key,0);
  const snapshot = current.snapshot;
  const hasPermission = useCallback((permission,complexId=null) => hasAdminPermission(snapshot,permission,complexId),[snapshot]);
  return {
    adminKind:snapshot?.adminKind ?? null,
    adminPermissions:snapshot?.permissions ?? [],
    adminPermissionsLoading:current.loading,
    adminPermissionsError:current.error,
    adminPermissionsRevalidating:current.revalidating,
    hasAdminPermission:hasPermission,
    reloadAdminPermissions,
  };
}
