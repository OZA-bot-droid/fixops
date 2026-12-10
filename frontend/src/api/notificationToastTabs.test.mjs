import test from "node:test";
import assert from "node:assert/strict";
import {claimNotificationToast,notificationToastScope} from "./notificationToastTabs.mjs";
function fixture(){
 const map=new Map();let tail=Promise.resolve();
 return {storage:{getItem:k=>map.get(k)??null,setItem:(k,v)=>map.set(k,v)},locks:{request:(_k,_opts,fn)=>{const p=tail.then(fn);tail=p.catch(()=>{});return p;}},current:()=>true,scope:"a",id:"9007199254740993",now:()=>1000};
}
test("concurrent tabs claim same notification once",async()=>{const f=fixture();assert.deepEqual(await Promise.all([claimNotificationToast(f),claimNotificationToast(f)]),[true,false]);});
test("different scopes and event ids remain independent",async()=>{const f=fixture();assert.equal(await claimNotificationToast(f),true);assert.equal(await claimNotificationToast({...f,scope:"b"}),true);assert.equal(await claimNotificationToast({...f,id:"9007199254740994"}),true);});
test("expired receipt can be claimed again",async()=>{const f=fixture();await claimNotificationToast(f);assert.equal(await claimNotificationToast({...f,now:()=>86401001}),true);});
test("stale scope cannot claim, including while waiting for lock",async()=>{const f=fixture();let live=true;const p=claimNotificationToast({...f,current:()=>live});live=false;assert.equal(await p,false);assert.equal(await claimNotificationToast(f),true);});
test("unsupported or failing storage falls back to local delivery",async()=>{const f=fixture();assert.equal(await claimNotificationToast({...f,locks:null}),true);assert.equal(await claimNotificationToast({...f,storage:{getItem:()=>null,setItem:()=>{throw Error("quota")}}}),true);assert.equal(await claimNotificationToast({...f,id:"bad"}),false);});
test("scope includes household occupancy and normalizes numeric ids",()=>{const p={user:{id:1,accountType:"HOUSEHOLD",occupancyVersion:2,householdScope:{locationId:3}},organizationId:4,membershipId:5,role:"USER",kind:"BUILDING",complexId:6};assert.equal(notificationToastScope(p),notificationToastScope({...p,organizationId:"4"}));assert.notEqual(notificationToastScope(p),notificationToastScope({...p,user:{...p.user,occupancyVersion:3}}));});
