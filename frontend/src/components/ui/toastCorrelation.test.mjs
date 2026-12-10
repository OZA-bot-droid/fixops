import test from "node:test";
import assert from "node:assert/strict";
import {reportCreatedToastKey,createToastCorrelation} from "./toastCorrelation.mjs";
test("API and broker report creation use the same exact ID key",()=>{const accept=createToastCorrelation();assert.equal(accept(reportCreatedToastKey("WORK_ORDER_REPORTED",42)),true);assert.equal(accept(reportCreatedToastKey("WORK_ORDER_REPORTED","42")),false);});
test("broker first also suppresses later API confirmation",()=>{const accept=createToastCorrelation();const key=reportCreatedToastKey("WORK_ORDER_REPORTED","9007199254740993");assert.equal(accept(key),true);assert.equal(accept(key),false);});
test("repeatable assignment and completion are not correlated by resource",()=>{const accept=createToastCorrelation();for(const type of ["WORK_ORDER_ASSIGNED","WORK_ORDER_COMPLETED"]) {assert.equal(reportCreatedToastKey(type,"42"),null);assert.equal(accept(null),true);assert.equal(accept(null),true);}});
test("different reports and provider scopes remain independent",()=>{const a=createToastCorrelation(),b=createToastCorrelation();assert.equal(a("report-created:1"),true);assert.equal(a("report-created:2"),true);assert.equal(b("report-created:1"),true);});
test("bounded expiry and invalid identifiers",()=>{let time=0;const a=createToastCorrelation({now:()=>time,ttl:10,limit:2});assert.equal(a("a"),true);a("b");a("c");assert.equal(a("a"),true);time=10;assert.equal(a("a"),true);assert.equal(reportCreatedToastKey("WORK_ORDER_REPORTED",9007199254740992),null);});
