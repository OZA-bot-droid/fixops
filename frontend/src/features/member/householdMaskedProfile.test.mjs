import test from 'node:test';
import assert from 'node:assert/strict';
import {parseMaskedProfile} from './householdMaskedProfile.mjs';
const raw={memberId:'4',occupancyVersion:'2',profileSource:'ROSTER',maskedName:'***',maskedContact:'***-****-1234'};
test('masked response only',()=>assert.deepEqual(parseMaskedProfile({...raw,secret:'drop'},'4','2'),{profileSource:'ROSTER',maskedName:'***',maskedContact:'***-****-1234'}));
test('reject plaintext',()=>{for(const x of [{maskedName:'홍길동'},{maskedContact:'01012341234'}])assert.throws(()=>parseMaskedProfile({...raw,...x},'4','2'));});
test('reject stale version and member',()=>{assert.throws(()=>parseMaskedProfile(raw,'5','2'));assert.throws(()=>parseMaskedProfile(raw,'4','3'));});
test('reject inconsistent source',()=>{assert.throws(()=>parseMaskedProfile({...raw,profileSource:'NONE'},'4','2'));assert.throws(()=>parseMaskedProfile({...raw,maskedName:null},'4','2'));});
test('optional manual contact',()=>assert.equal(parseMaskedProfile({...raw,profileSource:'MANUAL',maskedContact:null},'4','2').maskedContact,null));
