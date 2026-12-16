import test from 'node:test';
import assert from 'node:assert/strict';
import { validateReviewPage, reviewDate, reviewResultLabel, reviewSourceLabel } from './platformReviewPolicy.mjs';
const iso='2026-12-15T00:00:00Z';
const org={id:'9223372036854775807',review_type:'ORGANIZATION',organization_name:'조직',complex_name:null,organization_kind:'FACTORY',applicant_name:'신청자',reviewer_name:'심사자',requested_at:iso,reviewed_at:iso,event_at:iso,review_result:'ACTIVE',review_reason:null,road_address:null,kapt_code:null,address_collision_confirmed:null,source:'CAPTURED'};
const envelope=(items,hasNext=false)=>({items,hasNext,page:0,size:20});
test('valid history keeps bigint identifier and validates scope type',()=>{
  assert.equal(validateReviewPage(envelope([org]),'organization',0,20).items[0].id,org.id);
  assert.throws(()=>validateReviewPage(envelope([org]),'complex',0,20));
});
test('invalid id, duplicate and mismatched pagination rejected',()=>{
  for(const rows of [[{...org,id:'9223372036854775808'}],[{...org,id:1}],[org,org]])assert.throws(()=>validateReviewPage(envelope(rows),'organization',0,20));
  assert.throws(()=>validateReviewPage(envelope([org],true),'organization',0,20));
  assert.throws(()=>validateReviewPage(envelope([org]),'organization',1,20));
});
test('ended legacy does not invent reviewer or reason',()=>{
  const row={...org,review_type:'COMPLEX',complex_name:'단지',organization_kind:'BUILDING',source:'LEGACY_ENDED',review_result:'UNKNOWN',reviewed_at:null,reviewer_name:null};
  assert.equal(validateReviewPage(envelope([row]),'complex',0,20).items[0].review_result,'UNKNOWN');
  assert.throws(()=>validateReviewPage(envelope([{...row,reviewer_name:'임의 심사자'}]),'complex',0,20));
  assert.throws(()=>validateReviewPage(envelope([{...row,review_result:'ACTIVE'}]),'complex',0,20));
  assert.equal(reviewResultLabel(row.review_result),'최초 심사 확인 불가');
});
test('date and source have safe fallback',()=>{
  assert.equal(reviewDate(null),'—');assert.equal(reviewDate('bad'),'—');
  assert.equal(reviewSourceLabel('LEGACY'),'기존 저장 정보');
  assert.equal(reviewResultLabel('unexpected'),'확인 불가');
});
