// Exact administrator scope; non-admin admission remains the existing RoleGuard's responsibility.
const rules={"/asset":["LOCATION_READ","ASSET_READ"],"/workorder":["REPORT_READ","WORKORDER_READ"],"/booking":["BOOKING_READ"],"/roster":["ROSTER_READ"],"/households/manage":["HOUSEHOLD_READ"]};
export function allowsAdminOperation(s,code){
 if(s?.activeRole!=="ADMIN"||s.activeOrganizationId==null||s.adminPermissionsLoading||s.adminPermissionsError||typeof s.hasAdminPermission!=="function")return false;
 const k=s.activeOrganizationKind,id=s.activeComplexId??null;
 if(k==="BUILDING"&&id===null||k==="FACTORY"&&id!==null||!["BUILDING","FACTORY"].includes(k))return false;
 return s.hasAdminPermission(code,id)===true;
}
export function allowsBusinessRoute(s,path){
 if(!Object.hasOwn(rules,path)&&path!=="/audit"&&path!=="/complexes/access"&&path!=="/complexes/manage"&&path!=="/complexes/register")return true;
 if(s?.activeRole!=="ADMIN")return true;
 if(s.adminPermissionsLoading||s.adminPermissionsError||s.activeOrganizationId==null)return false;
 if(["/audit","/complexes/manage","/complexes/register"].includes(path))return s.adminKind==="OWNER";
 if(path==="/complexes/access")return s.hasAdminPermission?.("MEMBER_READ",null)===true;
 if(["/roster","/households/manage"].includes(path)&&s.activeOrganizationKind!=="BUILDING")return false;
 return rules[path].some(code=>allowsAdminOperation(s,code));
}

// UI only: backend still checks resource ownership and each live operation.
export function staffOperation(ctx,code){return ctx?.role!=="ADMIN" || ctx.hasOperation?.(code)===true;}

// Pending applicants are verified by eligibleBuildingOrganizations and rechecked by the server.
// Active organizations require the live administrator snapshot for that exact organization.
export function eligibleComplexOrganizations(s,eligible,mode="manage"){
 const result=new Map();
 if(!(eligible instanceof Map)||!["manage","register"].includes(mode))return result;
 for(const [id,org] of eligible){
  if(String(org?.id)!==id)continue;
  if(org.status==="PENDING_APPROVAL"){result.set(id,org);continue;}
  if(org.status!=="ACTIVE"||s?.activeRole!=="ADMIN"||s.activeOrganizationKind!=="BUILDING"||
     String(s.activeOrganizationId)!==id||s.adminPermissionsLoading||s.adminPermissionsError)continue;
  if(s.adminKind==="OWNER"||(mode==="manage"&&s.adminKind==="DELEGATED"))result.set(id,org);
 }
 return result;
}
export function allowsBuildingOnboarding(s,eligible,mode="manage"){
 return eligibleComplexOrganizations(s,eligible,mode).size>0;
}
