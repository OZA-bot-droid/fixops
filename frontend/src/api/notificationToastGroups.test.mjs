import test from 'node:test';
import assert from 'node:assert/strict';
import { notificationToastGroups } from './notificationToastGroups.mjs';
const row=(id,type='ASSET_REGISTERED')=>({id:String(id),resource_id:String(id),event_type:type});
test('six assets are grouped without hiding other events',()=>{
 const result=notificationToastGroups([row(1),row(2),row(3,'INVENTORY_REQUESTED'),row(4),row(5),row(6),row(7)]);
 assert.equal(result.length,2);assert.equal(result[0].message,'신규 설비 6건이 등록되었습니다.');
 assert.match(result[1].message,/부품 요청/);
});
test('decision and BIGINT correlation stay independent of the visible name',()=>{
 const event={...row('9007199254740993','WORK_ORDER_REPORTED'),resource_name:'조명 고장'};
 const a=notificationToastGroups([event])[0];
 const b=notificationToastGroups([{...event,resource_name:null}])[0];
 assert.equal(a.message,'새로운 고장 신고 · 조명 고장');
 assert.equal(b.message,'새로운 고장 신고');
 assert.equal(a.options.correlationKey,b.options.correlationKey);
 assert.equal(notificationToastGroups([{...row(3,'MEMBER_JOIN_DECIDED'),decision:'REJECTED'}])[0].message,'조직 가입 심사 결과 (반려)');
});
test('single asset and empty snapshots',()=>{
 assert.equal(notificationToastGroups([]).length,0);
 assert.equal(notificationToastGroups([row(1)])[0].message,'새로운 설비 등록');
 assert.equal(notificationToastGroups([{...row(1),resource_name:'소방펌프'}])[0].message,'새로운 설비 등록 · 소방펌프');
});
