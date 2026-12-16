import json, os, pathlib, urllib.request, urllib.error, urllib.parse, hmac, time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from http.cookies import SimpleCookie
from auth import Sessions,verify
ROOT=pathlib.Path(__file__).parent/'static'
HASH=os.getenv('OPS_PASSWORD_HASH',''); KEY=os.getenv('OPS_INTERNAL_KEY','')
USER=os.getenv('OPS_USERNAME','ops-admin'); S=Sessions()
HOSTS={'localhost:8096','127.0.0.1:8096'}
BASE='http://monitoring:8095'
class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self,*a,**kw):return None
OPENER=urllib.request.build_opener(urllib.request.ProxyHandler({}),NoRedirect())
def audit(event): print(json.dumps({'timestamp':int(time.time()),'event':event,'actor':USER}),flush=True)
class Handler(BaseHTTPRequestHandler):
    def log_message(self,*a):pass
    def setup(self):
        super().setup();self.connection.settimeout(25)
    def token(self):
        try:
            c=SimpleCookie();c.load(self.headers.get('Cookie',''));return c['ops_session'].value if 'ops_session' in c else None
        except Exception:return None
    def reply(self,code,body,typ='application/json; charset=utf-8',cookie=None):
        if not isinstance(body,bytes):body=json.dumps(body,ensure_ascii=False).encode()
        self.send_response(code);self.send_header('Content-Type',typ);self.send_header('Content-Length',str(len(body)))
        for k,v in {'Cache-Control':'no-store','X-Content-Type-Options':'nosniff','X-Frame-Options':'DENY','Referrer-Policy':'no-referrer','Content-Security-Policy':"default-src 'none'; script-src 'self'; style-src 'self'; connect-src 'self'; frame-ancestors 'none'; base-uri 'none'; form-action 'self'"}.items():self.send_header(k,v)
        if cookie:self.send_header('Set-Cookie',cookie)
        self.end_headers();self.wfile.write(body)
    def allowed(self):
        if self.headers.get('Host') not in HOSTS:self.reply(403,{'error':'HOST_DENIED'});return False
        return True
    def do_POST(self):
        if not self.allowed():return
        if self.headers.get('Origin')!='http://'+self.headers['Host']:return self.reply(403,{'error':'ORIGIN_DENIED'})
        if self.path=='/ops/api/logout':
            S.revoke(self.token());audit('logout');return self.reply(200,{'ok':True},cookie='ops_session=; Path=/; HttpOnly; SameSite=Strict; Max-Age=0')
        if self.path!='/ops/api/login':return self.reply(404,{'error':'NOT_FOUND'})
        if not HASH or len(KEY)<43:return self.reply(503,{'error':'OPS_NOT_CONFIGURED'})
        if not S.attempt():return self.reply(429,{'error':'RATE_LIMIT'})
        try:
            size=int(self.headers.get('Content-Length','0'))
            if not 0<size<=4096:raise ValueError()
            data=json.loads(self.rfile.read(size)); password=data.get('password'); name=data.get('username')
            valid=verify(password,HASH)
            if not valid or not isinstance(name,str) or not hmac.compare_digest(name.encode(),USER.encode()):
                audit('login_failed');return self.reply(401,{'error':'INVALID_CREDENTIALS'})
        except (ValueError,TypeError,AttributeError):return self.reply(400,{'error':'INVALID_REQUEST'})
        S.revoke(self.token());token=S.issue();audit('login_success')
        self.reply(200,{'ok':True},cookie=f'ops_session={token}; Path=/; HttpOnly; SameSite=Strict; Max-Age=900')
    def do_GET(self):
        if not self.allowed():return
        p=urllib.parse.urlsplit(self.path)
        files={'/':('index.html','text/html; charset=utf-8'),'/console.js':('console.js','text/javascript; charset=utf-8'),'/console.css':('console.css','text/css; charset=utf-8')}
        if p.path in files:
            name,typ=files[p.path];return self.reply(200,(ROOT/name).read_bytes(),typ)
        if not S.valid(self.token()):return self.reply(401,{'error':'LOGIN_REQUIRED'})
        if p.path=='/ops/api/session':return self.reply(200,{'ok':True})
        paths={'/ops/api/status':('/internal/ops/monitoring',{'15','60','360','1440','10080'}),'/ops/api/observability':('/internal/ops/observability',{'15','60','360'})}
        if p.path not in paths:return self.reply(404,{'error':'NOT_FOUND'})
        target,windows=paths[p.path]; mins=urllib.parse.parse_qs(p.query).get('minutes',['15'])[0]
        if mins not in windows:return self.reply(400,{'error':'INVALID_WINDOW'})
        try:
            req=urllib.request.Request(BASE+target+'?minutes='+mins,headers={'X-Ops-Key':KEY})
            with OPENER.open(req,timeout=22) as r:
                raw=r.read(4_000_001)
                if len(raw)>4_000_000:raise ValueError('response too large')
                data=json.loads(raw);
                if not isinstance(data,dict) or 'data' not in data:raise ValueError()
            self.reply(200,data)
        except (OSError,ValueError,urllib.error.URLError):self.reply(503,{'error':'MONITOR_UNAVAILABLE'})
if __name__=='__main__':ThreadingHTTPServer(('0.0.0.0',8096),Handler).serve_forever()
