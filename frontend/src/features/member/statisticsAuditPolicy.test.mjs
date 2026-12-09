import test from "node:test";
import assert from "node:assert/strict";
import {allowsStatisticsAudit,validateStatisticsAuditPage} from "./statisticsAuditPolicy.mjs";
const scope={activeRole:"ADMIN",activeOrganizationId:"1",activeOrganizationKind:"BUILDING",activeComplexId:"2",adminKind:"OWNER",hasAdminPermission:(code,id)=>code==="STATISTICS_READ"&&id==="2"};
test("owner and exact scope required; loading and revocation hide panel",()=>{
 assert.equal(allowsStatisticsAudit(scope),true);
 for(const change of [{adminKind:"DELEGATED"},{activeComplexId:"3"},{adminPermissionsLoading:true},{adminPermissionsError:"offline"},{hasAdminPermission:()=>false},{activeRole:"USER"}])assert.equal(allowsStatisticsAudit({...scope,...change}),false);
});
const item=id=>({id,actorId:"5",membershipId:"6",requestedDays:30,outcome:"SUCCESS",failureType:null,occurredAt:"2026-12-09T00:00:00Z"});
const page={organizationId:"1",complexId:"2",items:[item("9007199254740994"),item("9007199254740993")],nextBeforeId:"9007199254740993"};
test("scope and bigint cursor are exact",()=>{
 assert.equal(validateStatisticsAuditPage(page,1,2,null,2),page);
 for(const value of [{...page,organizationId:"3"},{...page,complexId:"3"},{...page,nextBeforeId:"9"},{...page,items:[...page.items].reverse()},{...page,items:[item("9007199254740994"),item("9007199254740994")]}])assert.throws(()=>validateStatisticsAuditPage(value,1,2,null,2));
 assert.throws(()=>validateStatisticsAuditPage(page,1,2,"9007199254740994",2));
});
