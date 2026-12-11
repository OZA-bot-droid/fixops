import test from "node:test";
import assert from "node:assert/strict";
import {delegatedNotificationAccess,v4EventTitle,assetNotificationLink} from "./notificationV4Presentation.mjs";
test("inventory organization grant is exact",()=>{
 assert.equal(delegatedNotificationAccess((code,id)=>code==="PART_REQUEST_READ"&&id===null,12),true);
 assert.equal(delegatedNotificationAccess((code,id)=>code==="PART_REQUEST_READ"&&id===12,12),false);
 assert.equal(v4EventTitle("INVENTORY_REQUEST_DECIDED"),"부품 요청 심사 결과");
});

test("inventory routes use role-specific allowed tabs",()=>{
 assert.equal(assetNotificationLink("INVENTORY_REQUESTED","ADMIN"),"/inventory?tab=requests");
 assert.equal(assetNotificationLink("INVENTORY_REQUEST_DECIDED","TECHNICIAN"),"/inventory?tab=request");
 assert.equal(assetNotificationLink("INVENTORY_REQUESTED","USER"),null);
});
