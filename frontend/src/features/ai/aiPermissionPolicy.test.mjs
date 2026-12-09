import test from "node:test";
import assert from "node:assert/strict";
import {aiCapabilities,canAccessAI} from "./aiPermissionPolicy.mjs";
const scope=(grants=[],extra={})=>({activeRole:"ADMIN",activeOrganizationId:"20",activeOrganizationKind:"BUILDING",activeComplexId:"30",
  hasAdminPermission:(code,id=null)=>grants.includes(id===null?code:code+":"+id),...extra});
test("exact complex chat grant and org document grants",()=>{
  assert.equal(canAccessAI(scope(["AI_CHAT"])),false);
  assert.equal(canAccessAI(scope(["AI_CHAT:31"])),false);
  assert.equal(canAccessAI(scope(["AI_CHAT:30"])),true);
  assert.deepEqual(aiCapabilities(scope(["AI_CHAT:30","AI_DOCUMENT_READ","AI_DOCUMENT_WRITE","BOOKING_WRITE:30"])),
    {chat:true,documentRead:true,documentWrite:true,bookingHint:true});
  assert.equal(aiCapabilities(scope(["AI_CHAT:30","AI_DOCUMENT_READ:30"])).documentRead,false);
});
test("document read and write are independent and modal requires read",()=>{
  assert.equal(aiCapabilities(scope(["AI_CHAT:30","AI_DOCUMENT_WRITE"])).documentWrite,false);
  assert.equal(aiCapabilities(scope(["AI_CHAT:30","AI_DOCUMENT_READ"])).documentWrite,false);
  assert.equal(aiCapabilities(scope(["AI_CHAT:30","AI_DOCUMENT_READ"])).documentRead,true);
  assert.equal(aiCapabilities(scope(["AI_CHAT:30","AI_DOCUMENT_READ","AI_DOCUMENT_WRITE"])).bookingHint,false);
});
test("loading revocation and scope switch deny immediately",()=>{
  const grants=["AI_CHAT:30","AI_DOCUMENT_READ"];
  for(const extra of [{adminPermissionsLoading:true},{adminPermissionsError:"offline"},{activeComplexId:"31"},{activeComplexId:null},{activeOrganizationId:null}])
    assert.equal(canAccessAI(scope(grants,extra)),false);
});
test("factory null scope and technician existing UI admission",()=>{
  assert.equal(canAccessAI(scope(["AI_CHAT"],{activeOrganizationKind:"FACTORY",activeComplexId:null})),true);
  assert.equal(canAccessAI(scope(["AI_CHAT"],{activeOrganizationKind:"FACTORY"})),false);
  assert.equal(aiCapabilities(scope([],{activeRole:"TECHNICIAN"})).chat,true);
  assert.equal(aiCapabilities(scope([],{activeRole:"TECHNICIAN"})).documentRead,false);
  for(const role of ["USER","PLATFORM_ADMIN",null])assert.equal(canAccessAI(scope(["AI_CHAT:30"],{activeRole:role})),false);
});
