export function memberCapabilities(s) {
 const none={owner:false,read:false,invite:false,manage:false};
 if(!s||s.activeRole!=="ADMIN"||s.activeOrganizationId==null||s.adminPermissionsLoading||s.adminPermissionsError||typeof s.hasAdminPermission!=="function")return none;
 return {owner:s.adminKind==="OWNER",read:s.hasAdminPermission("MEMBER_READ")===true,invite:s.hasAdminPermission("TECHNICIAN_INVITE")===true,manage:s.hasAdminPermission("TECHNICIAN_MANAGE")===true};
}
export function memberRouteAllowed(s,path){
 const c=memberCapabilities(s);
 if(path==="/members/permissions")return c.owner||(s?.activeOrganizationKind==="BUILDING"&&c.read);
 if(path==="/members/manage")return c.owner||c.read||c.invite;
 if(path==="/complexes/access")return c.read;
 return true;
}
export function canEditStaff(c,item,action){
 if(item?.account_type!=="PERSONAL"||item.status!=="ACTIVE"||item.role==="ADMIN")return false;
 return action==="role"?c.owner:action==="remove"&&(c.owner||(c.manage&&item.role==="TECHNICIAN"));
}
export function canEditComplex(c,item){
 return item?.role==="TECHNICIAN"&&c.manage;
}
