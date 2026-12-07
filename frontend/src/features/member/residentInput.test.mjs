import {test} from 'node:test';
import assert from 'node:assert/strict';
import {normalizeResidentContact as normalize, validateResidentInput as validate} from './residentInput.mjs';
for (const [label, input, expected] of [
 ['digits','01012345678','01012345678'],
 ['hyphens','010-1234-5678','01012345678'],
 ['spaces',' 010 1234 5678 ','01012345678'],
 ['international','+82 (10) 1234-5678','01012345678'],
 ['legacy 10-digit','011-123-4567','0111234567'],
 ['landline','02-1234-5678',null],
 ['foreign','+1 212 555 0123',null],
 ['missing plus','821012345678',null],
 ['letters','010-123A-5678',null],
 ['too short','010123456',null],
 ['too long','010123456789',null],
 ['full-width digits','０１０１２３４５６７８',null],
 ['invalid prefix','01212345678',null],
 ['blank','   ',null],
 ['null',null,null],
 ['length bound','010'+ ' '.repeat(25)+'12345678',null],
]) test(label,()=>assert.equal(normalize(input),expected));
test('trim without rewriting interior whitespace',()=>assert.deepEqual(validate('  Jean  김  ','010-1234-5678'),{name:'Jean  김',contact:'01012345678',nameError:'',contactError:'',valid:true}));
test('empty name',()=>assert.equal(validate('  ','01012345678').valid,false));
test('name max',()=>assert.equal(validate('가'.repeat(100),'01012345678').valid,true));
test('name over max',()=>assert.equal(validate('가'.repeat(101),'01012345678').valid,false));
test('contact error without name error',()=>{const r=validate('홍길동','123');assert.equal(r.valid,false);assert.equal(r.nameError,'');assert.ok(r.contactError)});
