import unittest
from check_auth_consistency import PREFIX, classify, compare

SID='12345678-1234-4234-8234-123456789012'
OTHER='22345678-1234-4234-8234-123456789012'
K=PREFIX+SID

def row(**changes):
    return dict({'sid':SID,'member_id':'12','revoked':False,'has_revoked_at':False,'created':900,'expiry':1600,'observed':1000,'active_tokens':1,'wrong_owner_tokens':0,'overlong_tokens':0,'unrevoked_tokens':1},**changes)

def check(r=None,obs=None,keys=None):
    return {x['code']:x['severity'] for x in classify({SID:r or row()},set() if keys is None else keys,{} if obs is None else obs,100)}

class ConsistencyTest(unittest.TestCase):
    def test_healthy(self): self.assertEqual(check(obs={K:('string','12',600000,100)}),{})
    def test_missing(self): self.assertEqual(check()['ACTIVE_REDIS_MISSING'],'WARNING')
    def test_grace(self): self.assertEqual(check(row(created=995))['ACTIVE_REDIS_MISSING'],'PENDING')
    def test_revoked(self): self.assertEqual(check(row(revoked=True,has_revoked_at=True,active_tokens=0,unrevoked_tokens=0)),{})
    def test_revoked_redis(self): self.assertEqual(check(row(revoked=True,has_revoked_at=True,active_tokens=0,unrevoked_tokens=0),{K:('string','12',600000,100)})['REVOKED_REDIS_ACTIVE'],'CRITICAL')
    def test_owner(self): self.assertEqual(check(obs={K:('string','13',600000,100)})['REDIS_OWNER_MISMATCH'],'CRITICAL')
    def test_no_ttl(self): self.assertEqual(check(obs={K:('string','12',-1,100)})['REDIS_NO_EXPIRY'],'CRITICAL')
    def test_ttl(self): self.assertEqual(check(obs={K:('string','12',300000,100)})['TTL_MISMATCH'],'WARNING')
    def test_token_count(self): self.assertEqual(check(row(active_tokens=2),{K:('string','12',600000,100)})['ACTIVE_TOKEN_COUNT'],'CRITICAL')
    def test_revoked_token(self): self.assertEqual(check(row(revoked=True,has_revoked_at=True))['REVOKED_TOKEN_NOT_REVOKED'],'CRITICAL')
    def test_expired(self): self.assertEqual(check(row(expiry=980,active_tokens=0),{K:('string','12',10000,100)})['EXPIRED_REDIS_ACTIVE'],'CRITICAL')
    def test_orphan(self): self.assertEqual(check(obs={K:('string','12',600000,100),PREFIX+OTHER:('string','12',600000,100)},keys={PREFIX+OTHER})['REDIS_ORPHAN'],'CRITICAL')
    def test_malformed(self): self.assertEqual(check(keys={PREFIX+'invalid'})['MALFORMED_REDIS_KEY'],'CRITICAL')
    def test_wrong_type(self): self.assertEqual(check(obs={K:('list',None,600000,100)})['REDIS_WRONG_TYPE'],'CRITICAL')
    def test_token_owner(self): self.assertEqual(check(row(wrong_owner_tokens=1))['TOKEN_OWNER_MISMATCH'],'CRITICAL')
    def test_compare(self):
        a={'sid':SID,'code':'X','severity':'WARNING'}; b={'sid':SID,'code':'Y','severity':'CRITICAL'}
        self.assertEqual(compare({'issues':[a,b]},{'issues':[a]}),([a],[],[b]))
    def test_pending_not_persistent(self):
        a={'sid':SID,'code':'X','severity':'PENDING'}; b={**a,'severity':'WARNING'}
        self.assertEqual(compare({'issues':[a]},{'issues':[b]}),([],[b],[]))
    def test_expiry_near_boundary(self): self.assertEqual(check(row(expiry=1002,active_tokens=0)),{})

if __name__=='__main__': unittest.main()
