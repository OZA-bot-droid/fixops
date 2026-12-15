import test from "node:test";
import assert from "node:assert/strict";
import {validId,scopeParams,canShowNotifications,parseCount,parsePage,eventTitle,retryDelay,abortableDelay,runNotificationLoop,reconcileNotificationToasts,toastProviderScope} from "./notificationPolicy.mjs";
const scope={user:{id:1,emailVerified:true},organizationId:2,membershipId:3,role:"ADMIN",kind:"BUILDING",complexId:4,adminKind:"OWNER",adminPermissionsLoading:false,adminPermissionsError:""};
const row={id:"9007199254740993",resource_id:"501",event_type:"WORK_ORDER_ASSIGNED",created_at:"2026-12-08T01:00:00Z",read_at:null};
test("BIGINT ids preserved and range checked",()=>{assert.equal(validId("9223372036854775807"),true);assert.equal(validId("9223372036854775808"),false);assert.equal(validId(9007199254740992),false);assert.equal(validId("0"),false);assert.equal(validId("1e3"),false);});
test("building scope params",()=>assert.deepEqual(scopeParams("9007199254740993",4),{organizationId:"9007199254740993",complexId:"4"}));
test("factory scope omits complex",()=>assert.deepEqual(scopeParams(2,null),{organizationId:"2"}));
test("invalid scope rejected",()=>assert.throws(()=>scopeParams(0,null),/INVALID_SCOPE/));
test("building scope and required identity",()=>{assert.equal(canShowNotifications(scope),true);assert.equal(canShowNotifications({...scope,complexId:null}),false);assert.equal(canShowNotifications({...scope,membershipId:null}),false);});
test("factory scope",()=>{assert.equal(canShowNotifications({...scope,kind:"FACTORY",complexId:null}),true);assert.equal(canShowNotifications({...scope,kind:"FACTORY"}),false);});
test("platform and unverified users excluded",()=>{assert.equal(canShowNotifications({...scope,user:{...scope.user,platformAdmin:true}}),false);assert.equal(canShowNotifications({...scope,user:{id:1,emailVerified:false}}),false);});
test("count must be a safe nonnegative integer",()=>{assert.equal(parseCount({count:0}),0);assert.equal(parseCount({count:140}),140);for(const x of [null,undefined,-1,"2",1.5,Infinity])assert.throws(()=>parseCount({count:x}),/INVALID_RESPONSE/);});
test("list preserves exact ids and null cursor",()=>assert.deepEqual(parsePage({items:[row],nextCursor:null}),{items:[row],nextCursor:null}));
test("optional names are normalized without weakening BIGINT validation",()=>{
 const page={items:[{...row,resource_name:"  펌프  "}],nextCursor:null};
 assert.equal(parsePage(page).items[0].resource_name,"펌프");
 assert.equal(parsePage({...page,items:[{...row,resource_name:123}]}).items[0].resource_name,null);
 assert.equal(parsePage(page).items[0].resource_id,"501");
 assert.throws(()=>parsePage({...page,items:[{...row,resource_id:9007199254740992,resource_name:"펌프"}]}));
});
test("invalid and duplicate list rows rejected",()=>{assert.throws(()=>parsePage({items:[row,row],nextCursor:null}));assert.throws(()=>parsePage({items:[{...row,id:1}],nextCursor:null}));assert.throws(()=>parsePage({items:[],nextCursor:"0"}));});
test("event labels and unknown code",()=>{assert.equal(eventTitle("WORK_ORDER_ASSIGNED"),"작업지시 배정");assert.equal(eventTitle("toString"),"업무 알림");});
test("backoff caps and rate limit",()=>{assert.equal(retryDelay({},1),2000);assert.equal(retryDelay({},2),4000);assert.equal(retryDelay({},100),60000);assert.equal(retryDelay({response:{status:429}},1),60000);assert.equal(retryDelay({response:{status:429,headers:{"retry-after":"90"}}},1),90000);});
test("abortable delay exits on abort",async()=>{const c=new AbortController();const p=abortableDelay(60000,c.signal);c.abort();await p;});
test("loop reconciles both changed and timeout",async()=>{const c=new AbortController(),out=[],waits=[true,false];await runNotificationLoop({signal:c.signal,current:()=>true,readCount:async()=>out.length,wait:async()=>waits.shift(),onCount:n=>{out.push(n);if(out.length===3)c.abort();},onError:()=>assert.fail(),delay:async()=>{}});assert.deepEqual(out,[0,1,2]);});
test("stale auth response cannot update",async()=>{const c=new AbortController();let active=true;await runNotificationLoop({signal:c.signal,current:()=>active,readCount:async()=>{active=false;return 2;},wait:()=>assert.fail(),onCount:()=>assert.fail(),onError:()=>assert.fail()});});
test("network error backoff and recovery",async()=>{const c=new AbortController(),delays=[],counts=[];let attempt=0;await runNotificationLoop({signal:c.signal,current:()=>true,readCount:async()=>{if(++attempt===1)throw new Error("network");return 3;},wait:async()=>{c.abort();return false;},onCount:n=>counts.push(n),onError:e=>assert.equal(e.message,"network"),delay:async n=>delays.push(n)});assert.deepEqual(delays,[2000]);assert.deepEqual(counts,[3]);});
test("abort while waiting discards result",async()=>{const c=new AbortController();let calls=0;await runNotificationLoop({signal:c.signal,current:()=>true,readCount:async()=>++calls,wait:async()=>{c.abort();return true;},onCount:()=>{},onError:()=>assert.fail(),delay:()=>assert.fail()});assert.equal(calls,1);});

test("toast baseline does not replay existing unread history",()=>{
  assert.deepEqual(reconcileNotificationToasts(null,[row]),{cursor:BigInt(row.id),fresh:[]});
});
test("toast reconciliation preserves BIGINT, ignores read and repeated rows",()=>{
  const newer={...row,id:"9007199254740995"},read={...row,id:"9007199254740994",read_at:"2026-12-08T02:00:00Z"};
  const result=reconcileNotificationToasts(BigInt(row.id),[newer,read,row]);
  assert.deepEqual(result,{cursor:BigInt(newer.id),fresh:[newer]});
  assert.deepEqual(reconcileNotificationToasts(result.cursor,[newer,read,row]).fresh,[]);
  assert.equal(reconcileNotificationToasts(result.cursor,[]).cursor,result.cursor);
});
test("toast burst displays newest three in chronological order",()=>{
  const items=[5,4,3,2,1].map(id=>({...row,id:String(id)}));
  assert.deepEqual(reconcileNotificationToasts(0n,items).fresh.map(x=>x.id),["3","4","5"]);
});
test("empty initial snapshot still allows future alerts",()=>{
  const initial=reconcileNotificationToasts(null,[]);
  assert.equal(initial.cursor,0n);
  assert.deepEqual(reconcileNotificationToasts(initial.cursor,[row]).fresh,[row]);
});

test("loop requests history reconciliation on signal and every third quiet wait",async()=>{
  const c=new AbortController(),flags=[],waits=[false,false,false,true,false];
  await runNotificationLoop({signal:c.signal,current:()=>true,readCount:async(_signal,meta)=>{flags.push(meta.reconcile);return 0;},wait:async()=>waits.shift(),onCount:()=>{if(flags.length===5)c.abort();},onError:()=>assert.fail(),delay:async()=>{}});
  assert.deepEqual(flags,[true,false,false,true,true]);
});
test("loop forces history reconciliation after transient failure",async()=>{
  const c=new AbortController(),flags=[];let calls=0;
  await runNotificationLoop({signal:c.signal,current:()=>true,readCount:async(_signal,meta)=>{flags.push(meta.reconcile);if(++calls===2)throw Error("network");return 0;},wait:async()=>false,onCount:()=>{if(calls===3)c.abort();},onError:()=>{},delay:async()=>{}});
  assert.deepEqual(flags,[true,false,true]);
});

test("delegated notification access requires exact report grant and ready snapshot",()=>{const d={...scope,adminKind:"DELEGATED",hasAdminPermission:(code,id)=>code==="REPORT_READ"&&id===4};assert.equal(canShowNotifications(d),true);assert.equal(canShowNotifications({...d,complexId:5}),false);assert.equal(canShowNotifications({...d,adminPermissionsLoading:true}),false);assert.equal(canShowNotifications({...d,adminPermissionsError:"offline"}),false);assert.equal(canShowNotifications({...d,hasAdminPermission:()=>false}),false);assert.equal(canShowNotifications({...scope,adminKind:undefined}),false);});
test("technician and user do not depend on administrator grant snapshot",()=>{for(const role of ["TECHNICIAN","USER"])assert.equal(canShowNotifications({...scope,role,adminPermissionsLoading:true}),true);});
test("provider scope changes on notification revocation and household home change",()=>{const p={...scope,notificationAllowed:true};assert.notEqual(toastProviderScope(p),toastProviderScope({...p,notificationAllowed:false}));assert.equal(toastProviderScope(p),toastProviderScope({...p,organizationId:"2"}));const h={...p,user:{id:1,accountType:"HOUSEHOLD",occupancyVersion:2,householdScope:{locationId:3}}};assert.notEqual(toastProviderScope(h),toastProviderScope({...h,user:{...h.user,householdScope:{locationId:4}}}));});
