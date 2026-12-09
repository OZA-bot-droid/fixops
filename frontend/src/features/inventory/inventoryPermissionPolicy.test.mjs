import test from "node:test";
import assert from "node:assert/strict";
import {inventoryTabKeys,canAccessInventory,partCapabilities,canSavePartForm,usageCapabilities,canReturnOwnUsage,requestCapabilities,canDecideRequest,canReceiveRequest} from "./inventoryPermissionPolicy.mjs";
const scope=(permissions=[],extra={})=>({activeRole:"ADMIN",activeOrganizationId:20,activeComplexId:30,hasAdminPermission:(code,complex=null)=>permissions.includes(complex===null?code:code+":"+complex),...extra});
test("no grants or unavailable grants deny access",()=>{
 assert.equal(canAccessInventory(scope()),false);
 assert.equal(canAccessInventory(scope(["PART_READ"],{adminPermissionsLoading:true})),false);
 assert.equal(canAccessInventory(scope(["PART_READ"],{adminPermissionsError:"offline"})),false);
});
test("only permitted tabs",()=>{
 assert.deepEqual(inventoryTabKeys(scope(["PART_READ"])),["list"]);
 assert.deepEqual(inventoryTabKeys(scope(["STOCK_READ"])),["usage","history"]);
 assert.deepEqual(inventoryTabKeys(scope(["PART_REQUEST_READ"])),["requests"]);
 assert.deepEqual(inventoryTabKeys(scope(["PART_READ","PART_WRITE","STOCK_WRITE"])),["list","receive","usage"]);
});
test("usage read and write independent of public workorder read",()=>{
 const grants=["PART_READ","STOCK_READ","STOCK_WRITE","WORKORDER_READ:30"];
 assert.ok(inventoryTabKeys(scope(grants)).includes("usage"));
 assert.ok(inventoryTabKeys(scope(grants,{activeComplexId:31})).includes("usage"));
 assert.equal(usageCapabilities(scope(grants,{activeComplexId:31})).workOrders,false);
 assert.equal(usageCapabilities(scope(["STOCK_READ"])).read,true);
 assert.equal(usageCapabilities(scope(["STOCK_READ"])).write,false);
 assert.equal(usageCapabilities(scope(["PART_READ","STOCK_WRITE"])).read,false);
 assert.equal(usageCapabilities(scope(["PART_READ","STOCK_WRITE"])).write,true);
 assert.equal(usageCapabilities(scope(["STOCK_WRITE"])).write,false);
});
test("only original technician may return via the current UI policy",()=>{
 const usage={usedById:5,returnable:2};
 const tech=usageCapabilities(scope([],{activeRole:"TECHNICIAN"}));
 assert.equal(canReturnOwnUsage(usage,5,tech),true);
 assert.equal(canReturnOwnUsage(usage,6,tech),false);
 assert.equal(canReturnOwnUsage({...usage,returnable:0},5,tech),false);
 assert.equal(canReturnOwnUsage(usage,5,usageCapabilities(scope(["STOCK_WRITE"]))),false);
});
test("technician preserved and users denied",()=>{
 assert.deepEqual(inventoryTabKeys(scope([],{activeRole:"TECHNICIAN"})),["use","request","usages"]);
 assert.deepEqual(inventoryTabKeys(scope([],{activeRole:"USER"})),[]);
 assert.deepEqual(inventoryTabKeys(scope(["PART_READ"],{activeOrganizationId:null})),[]);
});

test("registration and receipt modes are independent",()=>{
 assert.deepEqual(inventoryTabKeys(scope(["PART_WRITE"])),["receive"]);
 assert.deepEqual(partCapabilities(scope(["PART_READ","STOCK_WRITE"])).modes,["existing"]);
 assert.deepEqual(partCapabilities(scope(["PART_READ","PART_WRITE"])).modes,["new","existing"]);
 assert.deepEqual(partCapabilities(scope(["STOCK_WRITE"])).modes,[]);
});
test("save rejects unauthorized side effects before any write",()=>{
 const writer=partCapabilities(scope(["PART_WRITE"]));
 const receiver=partCapabilities(scope(["PART_READ","STOCK_WRITE"]));
 assert.equal(canSavePartForm(writer,{mode:"new",quantity:0}),true);
 assert.equal(canSavePartForm(writer,{mode:"new",quantity:1}),false);
 assert.equal(canSavePartForm(receiver,{mode:"existing",quantity:2}),true);
 assert.equal(canSavePartForm(receiver,{mode:"existing",quantity:2,changes:true}),false);
 assert.equal(canSavePartForm(receiver,{mode:"existing",quantity:2,requestLinked:true}),false);
 assert.equal(canSavePartForm(partCapabilities(scope(["PART_READ","STOCK_WRITE","PART_REQUEST_READ"])),{mode:"existing",quantity:2,requestLinked:true}),true);
});

test("request creation and listing are independently admitted",()=>{
 assert.deepEqual(inventoryTabKeys(scope(["PART_REQUEST_WRITE"])),["request"]);
 assert.deepEqual(inventoryTabKeys(scope(["PART_REQUEST_READ"])),["requests"]);
 assert.equal(requestCapabilities(scope(["PART_REQUEST_WRITE"])).partRead,false);
 assert.equal(requestCapabilities(scope([],{activeRole:"TECHNICIAN"})).write,true);
 assert.equal(requestCapabilities(scope(["PART_REQUEST_WRITE"],{adminPermissionsLoading:true})).write,false);
});
test("ordinary approval, composite approval and cancellation",()=>{
 const c=requestCapabilities(scope(["PART_REQUEST_READ","PART_REQUEST_APPROVE"]));
 const ordinary={requestType:"STOCK",partId:1,quantity:2,status:"REQUESTED"};
 const change={...ordinary,quantity:0};
 const reactivate={...ordinary,requestType:"REACTIVATE"};
 assert.equal(canDecideRequest(c,ordinary,true),true);
 for(const r of [change,reactivate]){
  assert.equal(canDecideRequest(c,r,true),false);
  assert.equal(canDecideRequest(c,r,false),true);
  assert.equal(canDecideRequest({...c,partWrite:true},r,true),true);
 }
 assert.equal(canDecideRequest(c,{...ordinary,status:"APPROVED"},false),true);
 assert.equal(canDecideRequest(c,{...ordinary,status:"APPROVED",receivedAt:"date"},false),false);
 assert.equal(canDecideRequest(c,{...change,status:"APPROVED"},false),false);
 assert.equal(canDecideRequest(c,{...ordinary,requestType:"UNKNOWN"},true),false);
});
test("linked receipt requires matching form permissions",()=>{
 const c=requestCapabilities(scope(["PART_REQUEST_READ","PART_READ","STOCK_WRITE"]));
 const r={requestType:"STOCK",status:"APPROVED",quantity:2,partId:1};
 assert.equal(canReceiveRequest(c,r),true);
 assert.equal(canReceiveRequest(c,{...r,partId:null}),false);
 assert.equal(canReceiveRequest({...c,partWrite:true},{...r,partId:null}),true);
 assert.equal(canReceiveRequest(c,{...r,quantity:0}),false);
 assert.equal(canReceiveRequest(c,{...r,receivedAt:"date"}),false);
 assert.equal(canReceiveRequest({...c,read:false},r),false);
});

test("all 128 admin permission combinations preserve independent tab requirements",()=>{
 const codes=["PART_READ","PART_WRITE","STOCK_READ","STOCK_WRITE","PART_REQUEST_READ","PART_REQUEST_WRITE","PART_REQUEST_APPROVE"];
 for(let mask=0;mask<128;mask++){
  const grants=codes.filter((_,index)=>mask&(1<<index));
  const has=code=>grants.includes(code);
  const s=scope(grants), expected=[];
  if(has("PART_READ"))expected.push("list");
  if(has("PART_WRITE")||(has("PART_READ")&&has("STOCK_WRITE")))expected.push("receive");
  if(has("STOCK_READ")||(has("PART_READ")&&has("STOCK_WRITE")))expected.push("usage");
  if(has("STOCK_READ"))expected.push("history");
  if(has("PART_REQUEST_READ"))expected.push("requests");
  if(has("PART_REQUEST_WRITE"))expected.push("request");
  assert.deepEqual(inventoryTabKeys(s),expected,grants.join(","));
  assert.equal(canAccessInventory(s),expected.length>0);
  assert.deepEqual(inventoryTabKeys({...s,adminPermissionsLoading:true}),[]);
  assert.deepEqual(inventoryTabKeys({...s,adminPermissionsError:"offline"}),[]);
 }
});
test("factory workorder permission uses org scope only",()=>{
 assert.equal(usageCapabilities(scope(["WORKORDER_READ"],{activeOrganizationKind:"FACTORY",activeComplexId:null})).workOrders,true);
 assert.equal(usageCapabilities(scope(["WORKORDER_READ:30"],{activeOrganizationKind:"FACTORY",activeComplexId:30})).workOrders,false);
 assert.equal(usageCapabilities(scope(["WORKORDER_READ"],{activeOrganizationId:null,activeOrganizationKind:"FACTORY"})).workOrders,false);
});
