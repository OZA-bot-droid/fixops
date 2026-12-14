import { canUseOrganizationFeature, householdScope, isHousehold } from '../onboardingPolicy.js';
import { allowsAdminOperation } from '../businessPermissionPolicy.mjs';
import { partCapabilities, requestCapabilities } from '../../inventory/inventoryPermissionPolicy.mjs';
export function dashboardReady(user,s){
 return user?.platformAdmin!==true && canUseOrganizationFeature(user,s,{roles:['ADMIN','TECHNICIAN','USER']});
}
export function validWorkScope(user,s){
 if(!dashboardReady(user,s))return false;
 if(s.activeOrganizationKind==='FACTORY')return s.activeComplexId==null;
 if(s.activeOrganizationKind!=='BUILDING'||s.activeComplexId==null||s.complexesError||s.complexesLoading)return false;
 if(isHousehold(user)){const h=householdScope(user);return !!h&&String(h.complexId)===String(s.activeComplexId)&&Number.isSafeInteger(Number(h.locationId))&&Number(h.locationId)>0;}
 return Array.isArray(s.complexes)&&s.complexes.some(c=>String(c.id)===String(s.activeComplexId));
}
export function dashboardPlan(user,s,visibleNav=[]){
 if(!validWorkScope(user,s))return [];
 const has=p=>visibleNav.some(n=>n.url===p), role=s.activeRole, admin=role==='ADMIN';
 const op=c=>!admin||allowsAdminOperation(s,c);
 const plan=[];
 if(has('/workorder')){
  if(op('REPORT_READ'))plan.push({key:'reports',title:role==='USER'?'나의 신고':role==='TECHNICIAN'?'접수 가능한 신고':'미접수 신고',path:'/workorder?tab=report',icon:'clipboard',status:role==='USER'?undefined:'REPORTED',mine:role==='USER'});
  if(role!=='USER'&&op('WORKORDER_READ'))plan.push({key:'orders',title:role==='TECHNICIAN'?'나의 진행 중 작업':'진행 중 작업',path:'/workorder?tab=order',icon:'wrench',status:'IN_PROGRESS',mine:role==='TECHNICIAN'});
 }
 if(has('/booking')&&op('BOOKING_READ'))plan.push({key:'bookings',title:role==='ADMIN'?'확정 예약':'나의 확정 예약',path:'/booking',icon:'calendar',status:'CONFIRMED'});
 if(has('/inventory')){
  if(admin&&partCapabilities(s).read)plan.push({key:'parts',title:'재고 부족 품목',path:'/inventory',icon:'boxes'});
  if(requestCapabilities(s).read)plan.push({key:'requests',title:admin?'대기 중 부품 요청':'나의 대기 중 부품 요청',path:'/inventory',icon:'boxes',status:'REQUESTED'});
 }
 return plan;
}
export function validatePage(page){
 if(!Array.isArray(page?.content)||!Number.isSafeInteger(page.totalElements)||page.totalElements<0||page.totalElements<page.content.length)throw Error('INVALID_RESPONSE');
 return page;
}
