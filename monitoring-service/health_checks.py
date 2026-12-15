"""Bounded, read-only service probes. No response bodies or credentials returned."""
import json, os, socket, subprocess, urllib.request, urllib.error, re
from html.parser import HTMLParser

class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self,*args,**kwargs): return None
OPENER=urllib.request.build_opener(urllib.request.ProxyHandler({}),NoRedirect())
def http(url, body=None, headers=None):
    with OPENER.open(urllib.request.Request(url,data=body,headers=headers or {}),timeout=3) as r:
        return r.status,r.read(1_000_001)

class Shell(HTMLParser):
    def __init__(self): super().__init__(); self.root=False; self.script=False
    def handle_starttag(self,tag,attrs):
        a=dict(attrs)
        if a.get('id')=='root': self.root=True
        if tag=='script' and a.get('type')=='module' and a.get('src','').startswith(('/assets/','/src/')): self.script=True

def frontend(target):
    code,body=http(target); p=Shell();p.feed(body.decode('utf-8'))
    return ('UP','FixOps HTML 진입점 확인') if code==200 and p.root and p.script else ('UNKNOWN','FixOps HTML 진입점 미확인')

def mcp(target):
    payload={'jsonrpc':'2.0','id':1,'method':'initialize','params':{'protocolVersion':'2025-03-26','capabilities':{},'clientInfo':{'name':'fixops-monitor','version':'1.0'}}}
    _,body=http(target,json.dumps(payload).encode(),{'Content-Type':'application/json','Accept':'application/json, text/event-stream'})
    raw=body.decode('utf-8'); rows=[line[5:].strip() for line in raw.splitlines() if line.startswith('data:')]
    for candidate in rows or [raw]:
        obj=json.loads(candidate); result=obj.get('result',{})
        if obj.get('jsonrpc')=='2.0' and obj.get('id')==1 and isinstance(result.get('protocolVersion'),str) and isinstance(result.get('serverInfo'),dict):
            return 'UP','MCP initialize 응답 정상 · Tool 미검증'
    return 'UNKNOWN','MCP 초기화 응답 미확인'

def postgres(target):
    host,port=target; password=os.getenv('MONITOR_PG_PASSWORD','')
    if not password:
        with socket.create_connection(target,timeout=3): pass
        return 'REACHABLE','TCP 연결 가능 · 전용 DB 검사 계정 미설정'
    env=dict(os.environ,PGPASSWORD=password,PGCONNECT_TIMEOUT='3',PGOPTIONS='-c default_transaction_read_only=on -c statement_timeout=2000')
    try:
        r=subprocess.run(['psql','-X','-w','-h',host,'-p',str(port),'-U','fixops_monitor','-d','postgres','-Atq','-v','ON_ERROR_STOP=1','-c','SELECT 1'],env=env,capture_output=True,timeout=4)
    except FileNotFoundError: return 'UNKNOWN','SQL 검사 클라이언트 미설치'
    if r.returncode==0 and r.stdout.strip()==b'1': return 'UP','전용 계정 SELECT 1 정상'
    return 'UNKNOWN','SQL 검사 실패 · 인증 및 DB 상태 확인 필요'

def redis(target):
    password=os.getenv('MONITOR_REDIS_PASSWORD',''); user=os.getenv('MONITOR_REDIS_USER','default')
    def command(sock, *parts):
        values=[x.encode() for x in parts]; sock.sendall(b'*'+str(len(values)).encode()+b'\r\n'+b''.join(b'$'+str(len(x)).encode()+b'\r\n'+x+b'\r\n' for x in values))
        out=b''
        while not out.endswith(b'\r\n') and len(out)<1024:
            chunk=sock.recv(1)
            if not chunk: break
            out+=chunk
        return out
    with socket.create_connection(target,timeout=3) as sock:
        sock.settimeout(3)
        if not password: return 'REACHABLE','TCP 연결 가능 · Redis 검사 인증 미설정'
        if command(sock,'AUTH',user,password)!=b'+OK\r\n': return 'UNKNOWN','Redis 검사 인증 실패'
        if command(sock,'PING')==b'+PONG\r\n': return 'UP','Redis 인증 및 PING 정상'
        return 'UNKNOWN','Redis PING 응답 미확인'

def collector(target):
    code,_=http(target)
    return ('UP','Collector Health Extension 응답 정상') if code==200 else ('UNKNOWN','Collector Health 응답 미확인')

def monitoring(connect,now):
    # Do not call own HTTP endpoint in collector: check durable previous cycle instead.
    with connect() as c:
        row=c.execute("SELECT max(ts) FROM samples WHERE name<>'monitoring'").fetchone()
    if row and row[0] is not None and 0<=now-row[0]<=90: return 'UP','SQLite 및 최근 수집 기록 확인'
    return 'UNKNOWN','최근 수집 기록 없음 또는 지연'
