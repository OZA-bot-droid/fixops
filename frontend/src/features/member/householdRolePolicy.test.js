import { test } from "node:test";
import assert from "node:assert/strict";
import { canSeeNavigation, canUseOrganizationFeature } from "./onboardingPolicy.js";

const scope = (kind, role) => ({activeOrganizationId:20, activeComplexId:kind === "BUILDING" ? 30 : null, activeOrganizationKind:kind, activeRole:role});
const personal = (kind, role) => ({id:5,accountType:"PERSONAL",platformAdmin:false,emailVerified:true,memberships:[{organizationId:20,organizationKind:kind,role}]});
const household = {id:6,accountType:"HOUSEHOLD",platformAdmin:false,emailVerified:false,occupancyVersion:2,mustChangePassword:false,memberships:[{organizationId:20,organizationKind:"BUILDING",role:"USER"}],householdScope:{organizationId:20,complexId:30,locationId:40}};
const facility = {url:"/workorder",roles:["ADMIN","TECHNICIAN","USER"]};
test("personal BUILDING USER is excluded from facility navigation and feature access",()=>{
  assert.equal(canUseOrganizationFeature(personal("BUILDING","USER"),scope("BUILDING","USER"),facility),false);
  assert.equal(canSeeNavigation(personal("BUILDING","USER"),facility,scope("BUILDING","USER"),[]),false);
});
test("building staff and factory users retain existing feature access",()=>{
  for(const role of ["ADMIN","TECHNICIAN"])assert.equal(canUseOrganizationFeature(personal("BUILDING",role),scope("BUILDING",role),facility),true);
  assert.equal(canUseOrganizationFeature(personal("FACTORY","USER"),scope("FACTORY","USER"),facility),true);
});
test("household uses only its fixed organization and complex without email verification",()=>{
  const own=scope("BUILDING","USER");
  assert.equal(canSeeNavigation(household,facility,own,[]),true);
  assert.equal(canUseOrganizationFeature(household,{...own,activeComplexId:31},facility),false);
  assert.equal(canUseOrganizationFeature(household,{...own,activeOrganizationId:21},facility),false);
  assert.equal(canSeeNavigation(household,{url:"/members/manage",roles:["ADMIN"]},own,[]),false);
});
