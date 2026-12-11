import test from 'node:test';
import assert from 'node:assert/strict';
import {v4EventTitle,notificationResourceLabel} from './notificationV4Labels.mjs';
test('all candidate event labels are explicit',()=>{
  const expected={MEMBER_JOIN_DECIDED:'조직 가입 심사 결과',ASSET_REGISTERED:'새로운 설비 등록',INVENTORY_REQUESTED:'새로운 부품 요청',INVENTORY_REQUEST_DECIDED:'부품 요청 심사 결과',BOOKING_CONFIRMED:'방문 예약 확정',AI_DOCUMENT_INDEXED:'AI 문서 색인 완료'};
  for(const [type,label] of Object.entries(expected))assert.equal(v4EventTitle(type),label);
});
test('unknown event types and prototype names never select arbitrary labels',()=>{
  for(const type of ['toString','__proto__','UNKNOWN','WORK_ORDER_REPORTED'])assert.equal(v4EventTitle(type),null);
  assert.equal(notificationResourceLabel('WORK_ORDER_REPORTED','9007199254740993'),'업무 #9007199254740993');
  assert.equal(notificationResourceLabel('AI_DOCUMENT_INDEXED','9007199254740993'),'문서 #9007199254740993');
});
