import test from 'node:test';
import assert from 'node:assert/strict';
import { notificationToastGroups } from './notificationToastGroups.mjs';
const row=(id,type='ASSET_REGISTERED')=>({id:String(id),resource_id:String(id),event_type:type});
test('six assets are grouped without hiding other events',()=>{
 const result=notificationToastGroups([row(1),row(2),row(3,'INVENTORY_REQUESTED'),row(4),row(5),row(6),row(7)]);
 assert.equal(result.length,2);assert.equal(result[0].message,'신규 설비 6건이 등록되었습니다.');
 assert.match(result[1].message,/부품 요청/);
});
test('single asset and empty snapshots',()=>{
 assert.equal(notificationToastGroups([]).length,0);
 assert.match(notificationToastGroups([row(1)])[0].message,/#1/);
});
