import test from "node:test";
import assert from "node:assert/strict";
import {v4EventTitle,notificationResourceLabel,delegatedNotificationAccess,assetNotificationLink} from "./notificationV4Presentation.mjs";
test("known event labels and BIGINT strings",()=>{
  assert.equal(v4EventTitle("ASSET_REGISTERED"),"새로운 설비 등록");
  assert.equal(notificationResourceLabel("AI_DOCUMENT_INDEXED","9007199254740993"),"");
  assert.equal(notificationResourceLabel("AI_DOCUMENT_INDEXED","9007199254740993"," 매뉴얼.pdf "),"매뉴얼.pdf");
  for(const bad of [null,99,{}," ","x".repeat(501),"line\nfeed"])assert.equal(notificationResourceLabel("ASSET_REGISTERED","9",bad),"");
  assert.equal(v4EventTitle("toString"),null);
  assert.equal(notificationResourceLabel("toString","9"),"");
});
test("delegated access uses exact domain grants",()=>{
  const grant=(code,id)=>code==="ASSET_READ"&&id===4;
  assert.equal(delegatedNotificationAccess(grant,4),true);
  assert.equal(delegatedNotificationAccess(grant,5),false);
  assert.equal(delegatedNotificationAccess((code,id)=>code==="REPORT_READ"&&id===null,null),true);
  assert.equal(delegatedNotificationAccess((code,id)=>code==="AI_DOCUMENT_READ"&&id===4,4),true);
  assert.equal(delegatedNotificationAccess((code,id)=>code==="AI_DOCUMENT_READ"&&id===4,5),false);
  assert.equal(assetNotificationLink("AI_DOCUMENT_INDEXED","ADMIN"),"/ai");
  assert.equal(assetNotificationLink("AI_DOCUMENT_INDEXED","USER"),null);
  assert.equal(delegatedNotificationAccess(undefined,4),false);
});
test("asset route is staff-only and does not guess unsupported routes",()=>{
  assert.equal(assetNotificationLink("ASSET_REGISTERED","ADMIN"),"/asset");
  assert.equal(assetNotificationLink("ASSET_REGISTERED","USER"),null);
  assert.equal(assetNotificationLink("BOOKING_CONFIRMED","ADMIN"),"/booking");
  assert.equal(assetNotificationLink("BOOKING_CONFIRMED","TECHNICIAN"),"/booking");
  assert.equal(assetNotificationLink("BOOKING_CONFIRMED","USER"),"/booking");
  assert.equal(assetNotificationLink("BOOKING_CONFIRMED","PLATFORM_ADMIN"),null);
  assert.equal(delegatedNotificationAccess((code,id)=>code==="BOOKING_READ"&&id===4,4),true);
  assert.equal(delegatedNotificationAccess((code,id)=>code==="BOOKING_READ"&&id===4,5),false);
});
