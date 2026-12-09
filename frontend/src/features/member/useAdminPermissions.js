import { useEffect, useState } from "react";
import api, { unwrap } from "../../api/client";
import { validateAdminPermissions, hasAdminPermission, adminPermissionScopeKey, currentAdminPermissionState } from "./adminPermissionPolicy.mjs";

export function useAdminPermissions(active) {
  const key=adminPermissionScopeKey(active);
  const enabled=key!==null;
  const org = active?.organizationId, membership = active?.membershipId, kind = active?.organizationKind;
  const [state,setState] = useState({key:null,revision:-1,snapshot:null,loading:false,error:""});
  const [revision,setRevision] = useState(0);
  useEffect(()=>{
    if (!enabled) return;
    const controller = new AbortController();
    setState({key,revision,snapshot:null,loading:true,error:""});
    api.get(`/organizations/${org}/admin-permissions/mine`,{signal:controller.signal})
      .then(unwrap).then(value => {
        if (!controller.signal.aborted) setState({key,revision,snapshot:validateAdminPermissions(value,{organizationId:org,membershipId:membership,organizationKind:kind}),loading:false,error:""});
      }).catch(()=>{
        if (!controller.signal.aborted) setState({key,revision,snapshot:null,loading:false,error:"관리자 업무 권한을 확인할 수 없습니다."});
      });
    return ()=>controller.abort();
  },[enabled,org,membership,kind,revision]);
  function reloadAdminPermissions(){
    if (!enabled) return;
    setState({key,revision,snapshot:null,loading:true,error:""});
    setRevision(v=>v+1);
  }
  useEffect(()=>{
    if(!enabled)return;
    function refresh(){if(document.visibilityState==="visible")reloadAdminPermissions();}
    window.addEventListener("focus",refresh);
    return ()=>window.removeEventListener("focus",refresh);
  },[enabled,org,membership,kind]);
  const current=currentAdminPermissionState(state,key,revision);
  const snapshot=current.snapshot;
  return {
    adminKind:snapshot?.adminKind ?? null,
    adminPermissions:snapshot?.permissions ?? [],
    adminPermissionsLoading:current.loading,
    adminPermissionsError:current.error,
    hasAdminPermission:(permission,complexId=null)=>hasAdminPermission(snapshot,permission,complexId),
    reloadAdminPermissions
  };
}
