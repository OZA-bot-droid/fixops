import hashlib, hmac, secrets, threading, time

def password_hash(password, salt=None):
    salt = salt or secrets.token_hex(16)
    digest = hashlib.scrypt(password.encode(), salt=bytes.fromhex(salt), n=32768,r=8,p=1,maxmem=64*1024*1024).hex()
    return f'{salt}:{digest}'

def verify(password, expected):
    try:
        if not expected or not isinstance(password,str) or len(password)>256: return False
        salt, digest = expected.split(':')
        return hmac.compare_digest(password_hash(password,salt), expected)
    except (ValueError,TypeError): return False

class Sessions:
    def __init__(self, ttl=900):
        self.ttl=ttl; self.items={}; self.lock=threading.Lock(); self.attempts=[]
    def attempt(self):
        with self.lock:
            now=time.monotonic(); self.attempts=[t for t in self.attempts if now-t<60]
            if len(self.attempts)>=5:return False
            self.attempts.append(now);return True
    def issue(self):
        with self.lock:
            now=time.monotonic(); self.items={k:v for k,v in self.items.items() if v>now}
            if len(self.items)>=64: self.items.pop(min(self.items,key=self.items.get))
            token=secrets.token_urlsafe(32);self.items[token]=now+self.ttl;return token
    def valid(self,token):
        with self.lock:return bool(token and self.items.get(token,0)>time.monotonic())
    def revoke(self,token):
        with self.lock:self.items.pop(token,None)
