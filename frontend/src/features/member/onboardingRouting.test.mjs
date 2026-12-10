import test from "node:test";
import assert from "node:assert/strict";
import { onboardingIntent, onboardingQuery, onboardingIntentForLocation, onboardingDestination, canApplyOrganization, canJoinOrganization, eligibleBuildingOrganizations, canUseOrganizationFeature, canSeeNavigation, householdScope } from "./onboardingPolicy.js";

const personal = { accountType: "PERSONAL", platformAdmin: false, emailVerified: true, memberships: [] };
test("verified personal accounts reach the selected onboarding route", () => {
  assert.equal(onboardingDestination(personal, "organization"), "/organizations/apply");
  assert.equal(onboardingDestination(personal, "member"), "/organizations/join");
  assert.equal(onboardingDestination(personal, "invitation"), "/organizations/apply");
});
test("unverified personal accounts preserve onboarding intent", () => {
  for (const intent of ["organization", "member", "invitation"]) {
    assert.equal(onboardingDestination({...personal, emailVerified: false}, intent), "/email-verification?onboarding=" + intent);
  }
});
test("protected route redirects infer only allowlisted intents", () => {
  assert.equal(onboardingIntentForLocation("/organizations/join/"), "member");
  assert.equal(onboardingIntentForLocation("/organizations/apply"), "organization");
  assert.equal(onboardingIntentForLocation("/organizations/apply", "?onboarding=invitation"), "invitation");
  assert.equal(onboardingIntentForLocation("/email-verification", "?onboarding=member"), "member");
  assert.equal(onboardingIntentForLocation("/workorder", "?onboarding=member"), "");
  assert.equal(onboardingIntentForLocation("/email-verification", "?onboarding=https://example.org"), "");
});
test("household, platform and affiliated accounts cannot enter personal onboarding", () => {
  for (const intent of ["organization", "member", "invitation"]) {
    for (const user of [null, {...personal, accountType:"HOUSEHOLD"}, {...personal, platformAdmin:true}, {...personal, platformAdmin:true, emailVerified:false}, {...personal, memberships:[{role:"ADMIN"}]}, {...personal, accountType:"UNKNOWN"}]) {
      assert.equal(onboardingDestination(user, intent), "/member");
    }
  }
});
test("unknown intents never become redirect destinations", () => {
  for (const intent of ["", "https://example.org", "//example.org", "constructor", "__proto__"]) {
    assert.equal(onboardingQuery(intent), "");
    assert.equal(onboardingDestination(personal, intent), "/member");
  }
  assert.equal(onboardingIntent("?onboarding=member"), "member");
});

test("onboarding menus and route eligibility agree for every account role", () => {
  const cases = [
    [personal, true],
    [{...personal, emailVerified:false}, false],
    [{...personal, platformAdmin:true}, false],
    [{...personal, accountType:"HOUSEHOLD"}, false],
    [{...personal, memberships:null}, false],
    [{...personal, memberships:[{role:"UNKNOWN"}]}, false],
    ...["ADMIN","TECHNICIAN","USER"].map(role => [{...personal, memberships:[{role}]}, false]),
  ];
  for (const [user, allowed] of cases) {
    assert.equal(canApplyOrganization(user), allowed);
    assert.equal(canJoinOrganization(user), allowed);
    assert.equal(canSeeNavigation(user,{url:"/organizations/apply",onboarding:true}), allowed);
    assert.equal(canSeeNavigation(user,{url:"/organizations/join",join:true}), allowed);
  }
});
test("only own pending building applications are eligible for complex registration", () => {
  const user = {...personal,id:7};
  const applications = [
    {id:10,applicantId:7,kind:"BUILDING",status:"PENDING_APPROVAL"},
    {id:11,applicantId:8,kind:"BUILDING",status:"PENDING_APPROVAL"},
    {id:12,applicantId:7,kind:"FACTORY",status:"PENDING_APPROVAL"},
    {id:13,applicantId:7,kind:"BUILDING",status:"REJECTED"},
  ];
  assert.deepEqual([...eligibleBuildingOrganizations(user,applications).keys()],["10"]);
  assert.equal(eligibleBuildingOrganizations({...user,emailVerified:false},applications).size,0);
  assert.equal(eligibleBuildingOrganizations({...user,accountType:"HOUSEHOLD"},applications).size,0);
});
test("household access stays within its exact organization and complex", () => {
  const user = {accountType:"HOUSEHOLD",platformAdmin:false,occupancyVersion:"1",mustChangePassword:false,
    memberships:[{role:"USER",organizationKind:"BUILDING",organizationId:"10"}],
    householdScope:{organizationId:"10",complexId:"20",locationId:"30"}};
  const scope = {activeRole:"USER",activeOrganizationKind:"BUILDING",activeOrganizationId:"10",activeComplexId:"20"};
  assert.ok(householdScope(user));
  assert.equal(canUseOrganizationFeature(user,scope,{roles:["USER"]}),true);
  assert.equal(canUseOrganizationFeature(user,{...scope,activeComplexId:"21"},{roles:["USER"]}),false);
  assert.equal(canUseOrganizationFeature(user,{...scope,activeOrganizationId:"11"},{roles:["USER"]}),false);
  assert.equal(canUseOrganizationFeature(user,scope,{roles:["ADMIN"]}),false);
  assert.equal(canSeeNavigation(user,{url:"/asset",roles:["USER"]},scope),false);
  assert.equal(householdScope({...user,mustChangePassword:true}),null);
});
test("personal building USER cannot substitute for a household account", () => {
  const scope={activeRole:"USER",activeOrganizationKind:"BUILDING",activeOrganizationId:"10"};
  const user={...personal,memberships:[{role:"USER",organizationKind:"BUILDING",organizationId:"10"}]};
  assert.equal(canUseOrganizationFeature(user,scope,{roles:["USER"]}),false);
  assert.equal(canUseOrganizationFeature({...user,memberships:[{role:"USER",organizationKind:"FACTORY",organizationId:"10"}]},{...scope,activeOrganizationKind:"FACTORY"},{roles:["USER"]}),true);
});
