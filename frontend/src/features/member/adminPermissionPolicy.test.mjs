import test from "node:test";
import assert from "node:assert/strict";
import { validateAdminPermissions, hasAdminPermission, adminPermissionScopeKey, currentAdminPermissionState, beginAdminPermissionCheck, canRecheckAdminPermissions, sameAdminPermissions } from "./adminPermissionPolicy.mjs";
const scope={organizationId:20,membershipId:9,organizationKind:"BUILDING"};
const raw={organizationId:"20",membershipId:"9",organizationKind:"BUILDING",adminKind:"DELEGATED",permissions:[{complexId:null,code:"STOCK_WRITE"},{complexId:"30",code:"WORKORDER_READ"}]};
test("exact scope and no implicit permission",()=>{
 const s=validateAdminPermissions(raw,scope);
 assert.equal(hasAdminPermission(s,"STOCK_WRITE"),true);
 assert.equal(hasAdminPermission(s,"STOCK_WRITE",30),false);
 assert.equal(hasAdminPermission(s,"PART_WRITE"),false);
 assert.equal(hasAdminPermission(s,"WORKORDER_READ",30),true);
 assert.equal(hasAdminPermission(s,"WORKORDER_READ",31),false);
 assert.equal(hasAdminPermission(null,"STOCK_WRITE"),false);
});
test("owner does not imply unlisted permissions",()=>{
 const s=validateAdminPermissions({...raw,adminKind:"OWNER",permissions:[]},scope);
 assert.equal(hasAdminPermission(s,"STOCK_WRITE"),false);
});
test("invalid scope and malformed grants fail closed",()=>{
 for(const value of [{...raw,membershipId:"10"},{...raw,organizationId:"21"},{...raw,adminKind:"UNKNOWN"},{...raw,permissions:[{code:"STOCK_WRITE"}]},{...raw,permissions:[raw.permissions[0],raw.permissions[0]]}]){
 assert.throws(()=>validateAdminPermissions(value,scope));
 }
});

test("old grants cannot survive scope or refresh generation changes",()=>{
 const active={...scope,role:"ADMIN"};
 const key=adminPermissionScopeKey(active);
 const snapshot=validateAdminPermissions(raw,scope);
 const state={key,revision:1,snapshot,loading:false,error:""};
 assert.equal(currentAdminPermissionState(state,key,1).snapshot,snapshot);
 for(const next of [{...active,organizationId:21},{...active,membershipId:10},{...active,organizationKind:"FACTORY"},{...active,role:"USER"}]){
  assert.equal(currentAdminPermissionState(state,adminPermissionScopeKey(next),1).snapshot,null);
 }
 assert.equal(currentAdminPermissionState(state,key,2).snapshot,null);
 assert.equal(currentAdminPermissionState(state,key,2).loading,true);
 assert.equal(currentAdminPermissionState({...state,error:"offline"},key,1).snapshot,null);
 assert.equal(currentAdminPermissionState(state,null,1).loading,false);
});
test("factory rejects complex grants and never inherits building permissions",()=>{
 const factory={...scope,organizationKind:"FACTORY"};
 assert.throws(()=>validateAdminPermissions({...raw,organizationKind:"FACTORY"},factory));
 const s=validateAdminPermissions({...raw,organizationKind:"FACTORY",permissions:[raw.permissions[0]]},factory);
 assert.equal(hasAdminPermission(s,"STOCK_WRITE"),true);
 assert.equal(hasAdminPermission(s,"STOCK_WRITE",30),false);
});

test("background check preserves only the exact validated scope",()=>{
 const key=adminPermissionScopeKey({...scope,role:"ADMIN"});
 const snapshot=validateAdminPermissions(raw,scope);
 const state={key,revision:0,snapshot,loading:false,error:""};
 const checking=beginAdminPermissionCheck(state,key,0,true);
 assert.equal(checking.snapshot,snapshot);
 assert.equal(checking.loading,false);
 assert.equal(checking.revalidating,true);
 assert.equal(currentAdminPermissionState(checking,key,0).snapshot,snapshot);
 assert.equal(beginAdminPermissionCheck(state,"other",0,true).snapshot,null);
 assert.equal(beginAdminPermissionCheck(state,key,1,true).snapshot,null);
 assert.equal(beginAdminPermissionCheck(state,key,0,false).snapshot,null);
 assert.equal(beginAdminPermissionCheck({...state,error:"offline"},key,0,true).snapshot,null);
});
test("automatic rechecks are throttled and only visible",()=>{
 assert.equal(canRecheckAdminPermissions(null,0,"visible"),true);
 assert.equal(canRecheckAdminPermissions(1000,30999,"visible"),false);
 assert.equal(canRecheckAdminPermissions(1000,31000,"visible"),true);
 assert.equal(canRecheckAdminPermissions(null,31000,"hidden"),false);
});
test("unchanged grants retain identity but revocation or ownership changes do not",()=>{
 const snapshot=validateAdminPermissions(raw,scope);
 const reordered=validateAdminPermissions({...raw,permissions:[...raw.permissions].reverse()},scope);
 const revoked=validateAdminPermissions({...raw,permissions:[]},scope);
 assert.equal(sameAdminPermissions(snapshot,reordered),true);
 assert.equal(sameAdminPermissions(snapshot,revoked),false);
 assert.equal(sameAdminPermissions(snapshot,validateAdminPermissions({...raw,adminKind:"OWNER"},scope)),false);
 assert.equal(hasAdminPermission(revoked,"WORKORDER_READ",30),false);
 const failed={key:"scope",revision:0,snapshot:null,loading:false,error:"offline"};
 assert.equal(currentAdminPermissionState(failed,"scope",0).snapshot,null);
});
