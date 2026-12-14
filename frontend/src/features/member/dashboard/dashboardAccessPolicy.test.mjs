import test from 'node:test';
import assert from 'node:assert/strict';
import {dashboardReady,validWorkScope,dashboardPlan,validatePage} from './dashboardAccessPolicy.mjs';
const nav=['/workorder','/booking','/inventory','/ai'].map(url=>({url}));
const personal=(role='ADMIN',kind='BUILDING')=>({id:'1',accountType:'PERSONAL',platformAdmin:false,emailVerified:true,memberships:[{role,organizationKind:kind,organizationId:'10'}]});
const scope=(role='ADMIN',kind='BUILDING',grants=[])=>({activeRole:role,activeOrganizationId:'10',activeOrganizationKind:kind,activeComplexId:kind==='BUILDING'?'20':null,complexes:[{id:'20'}],hasAdminPermission:code=>grants.includes(code)});
const keys=(u,s,n=nav)=>dashboardPlan(u,s,n).map(x=>x.key);
test('delegated administrator reads only granted operations',()=>{assert.deepEqual(keys(personal(),scope('ADMIN','BUILDING',['REPORT_READ','BOOKING_READ'])),['reports','bookings']);});
test('no grant or loading is fail closed',()=>{assert.deepEqual(keys(personal(),scope()),[]);assert.deepEqual(keys(personal(),{...scope('ADMIN','BUILDING',['REPORT_READ']),adminPermissionsLoading:true}),[]);});
test('sidebar admission is required independently',()=>{assert.deepEqual(keys(personal(),scope('ADMIN','BUILDING',['REPORT_READ']),[]),[]);});
test('technician uses own orders and booking role endpoint',()=>{const p=dashboardPlan(personal('TECHNICIAN'),scope('TECHNICIAN'),nav);assert.equal(p.find(x=>x.key==='orders').mine,true);assert.equal(p.find(x=>x.key==='reports').status,'REPORTED');assert.ok(!p.some(x=>x.key==='parts'));});
test('factory user gets only own reports and reservations',()=>{const u=personal('USER','FACTORY'),s=scope('USER','FACTORY');assert.deepEqual(keys(u,s),['reports','bookings']);assert.equal(dashboardPlan(u,s,nav)[0].mine,true);});
test('building personal USER rejected; household has fixed scope',()=>{assert.equal(dashboardReady(personal('USER'),scope('USER')),false);const u={...personal('USER'),accountType:'HOUSEHOLD',occupancyVersion:'1',mustChangePassword:false,householdScope:{organizationId:'10',complexId:'20',locationId:'30'}};assert.deepEqual(keys(u,scope('USER')),['reports','bookings']);assert.equal(validWorkScope(u,{...scope('USER'),activeComplexId:'21'}),false);});
test('missing or invalid complex and factory complex fail closed',()=>{assert.equal(validWorkScope(personal(),{...scope(),activeComplexId:null}),false);assert.equal(validWorkScope(personal(),{...scope(),complexesError:'failed'}),false);assert.equal(validWorkScope(personal('ADMIN','FACTORY'),{...scope('ADMIN','FACTORY'),activeComplexId:'20'}),false);});
test('invalid page cannot become a false zero',()=>{assert.throws(()=>validatePage({content:[]}));assert.throws(()=>validatePage({content:[{}],totalElements:0}));assert.equal(validatePage({content:[],totalElements:0}).totalElements,0);});

test('platform and unverified accounts do not query operational metrics',()=>{assert.equal(dashboardReady({...personal(),platformAdmin:true},scope()),false);assert.deepEqual(keys({...personal(),emailVerified:false},scope()),[]);});
test('inventory grants distinguish part list from requests',()=>{assert.deepEqual(keys(personal(),scope('ADMIN','BUILDING',['PART_READ'])),['parts']);assert.deepEqual(keys(personal(),scope('ADMIN','BUILDING',['PART_REQUEST_READ'])),['requests']);});
test('unsafe household location ID fails closed',()=>{const u={...personal('USER'),accountType:'HOUSEHOLD',occupancyVersion:'1',mustChangePassword:false,householdScope:{organizationId:'10',complexId:'20',locationId:'9007199254740993'}};assert.equal(validWorkScope(u,scope('USER')),false);});
