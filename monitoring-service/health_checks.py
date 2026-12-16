"""Bounded, read-only service probes. No response bodies or credentials returned."""
import json, os, socket, subprocess, urllib.request, urllib.error, urllib.parse, re
from html.parser import HTMLParser

class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self,*args,**kwargs): return None
OPENER=urllib.request.build_opener(urllib.request.ProxyHandler({}),NoRedirect())
def http(url, body=None, headers=None):
    with OPENER.open(urllib.request.Request(url,data=body,headers=headers or {}),timeout=3) as r:
        return r.status,r.read(1_000_001)

class Shell(HTMLParser):
    def __init__(self): super().__init__(); self.root=False; self.script=None
    def handle_starttag(self,tag,attrs):
        a=dict(attrs)
        if a.get('id')=='root': self.root=True
        if tag=='script' and a.get('type')=='module' and isinstance(a.get('src'),str):
            src=a['src']
            if re.fullmatch(r'/assets/[A-Za-z0-9_./-]+\.m?js',src) and '..' not in src.split('/'): self.script=src

def frontend(target):
    code,body=http(target); p=Shell();p.feed(body.decode('utf-8'))
    if code!=200 or not p.root or not p.script:
        return 'UNKNOWN','FixOps HTML 진입점 미확인'
    # Only same-origin, generated asset paths; never follow HTML-provided external URLs.
    asset=urllib.parse.urljoin(target,p.script)
    with OPENER.open(urllib.request.Request(asset,headers={'Range':'bytes=0-511'}),timeout=3) as response:
        mime=response.headers.get_content_type().lower()
        prefix=response.read(512).lstrip()
        if response.status in (200,206) and mime in ('application/javascript','text/javascript','application/ecmascript','text/ecmascript','application/x-javascript') and prefix and not prefix.startswith(b'<'):
            return 'UP','FixOps HTML 및 JavaScript 리소스 확인 · 브라우저 실행 미검증'
    return 'UNKNOWN','JavaScript 리소스 미확인'

def mcp(target):
    payload={'jsonrpc':'2.0','id':1,'method':'initialize','params':{'protocolVersion':'2025-03-26','capabilities':{},'clientInfo':{'name':'fixops-monitor','version':'1.0'}}}
    _,body=http(target,json.dumps(payload).encode(),{'Content-Type':'application/json','Accept':'application/json, text/event-stream'})
    raw=body.decode('utf-8'); rows=[line[5:].strip() for line in raw.splitlines() if line.startswith('data:')]
    for candidate in rows or [raw]:
        obj=json.loads(candidate); result=obj.get('result',{})
        if obj.get('jsonrpc')=='2.0' and obj.get('id')==1 and isinstance(result.get('protocolVersion'),str) and isinstance(result.get('serverInfo'),dict):
            version=result['protocolVersion']
            listing={'jsonrpc':'2.0','id':2,'method':'tools/list','params':{}}
            _,listing_body=http(target,json.dumps(listing).encode(),{'Content-Type':'application/json','Accept':'application/json, text/event-stream','MCP-Protocol-Version':version})
            listing_raw=listing_body.decode('utf-8')
            listing_rows=[line[5:].strip() for line in listing_raw.splitlines() if line.startswith('data:')]
            for entry in listing_rows or [listing_raw]:
                catalogue=json.loads(entry)
                if not isinstance(catalogue,dict) or catalogue.get('jsonrpc')!='2.0' or catalogue.get('id')!=2: continue
                listed=catalogue.get('result')
                tools=listed.get('tools') if isinstance(listed,dict) else None
                if isinstance(tools,list) and bool(tools) and all(isinstance(tool,dict) and isinstance(tool.get('name'),str) and tool.get('name') and isinstance(tool.get('inputSchema'),dict) for tool in tools):
                    return 'UP','MCP initialize 및 tools/list 정상 · Tool 실행 미검증'
            return 'UNKNOWN','MCP 초기화 정상 · Tool 목록 미확인'
    return 'UNKNOWN','MCP 초기화 응답 미확인'

def postgres(target):
    host,port=target; password=os.getenv('MONITOR_PG_PASSWORD','')
    if not password or password.startswith('REPLACE_'):
        return 'UNKNOWN','전용 DB 검사 계정 비밀번호 미설정 · SQL 미검증'
    env=dict(os.environ,PGPASSWORD=password,PGCONNECT_TIMEOUT='3',PGOPTIONS='-c default_transaction_read_only=on -c statement_timeout=2000')
    try:
        r=subprocess.run(['psql','-X','-w','-h',host,'-p',str(port),'-U','fixops_monitor','-d','postgres','-Atq','-v','ON_ERROR_STOP=1','-c','SELECT 1'],env=env,capture_output=True,timeout=4)
    except FileNotFoundError: return 'UNKNOWN','SQL 검사 클라이언트 미설치'
    if r.returncode==0 and r.stdout.strip()==b'1': return 'UP','전용 계정 SELECT 1 정상'
    return 'UNKNOWN','SQL 검사 실패 · 인증 및 DB 상태 확인 필요'

def redis(target):
    password=os.getenv('MONITOR_REDIS_PASSWORD',''); user=os.getenv('MONITOR_REDIS_USER','default')
    if not password or password.startswith('REPLACE_'):
        return 'UNKNOWN','Redis 검사 인증 미설정 · PING 미검증'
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
        if command(sock,'AUTH',user,password)!=b'+OK\r\n': return 'UNKNOWN','Redis 검사 인증 실패'
        if command(sock,'PING')==b'+PONG\r\n': return 'UP','Redis 인증 및 PING 정상'
        return 'UNKNOWN','Redis PING 응답 미확인'

def collector(target):
    code,_=http(target)
    return ('UP','Collector Health Extension 응답 정상') if code==200 else ('UNKNOWN','Collector Health 응답 미확인')

def monitoring(connect,now,expected):
    # Verify a complete recent collection cycle, not just one successful insert.
    with connect() as c:
        row=c.execute("SELECT max(ts) FROM samples WHERE name<>'monitoring' AND ts<=?",(now,)).fetchone()
        if row and row[0] is not None and 0<=now-row[0]<=90:
            names={item[0] for item in c.execute('SELECT name FROM samples WHERE ts=?',(row[0],)).fetchall()}
            if expected.issubset(names): return 'UP','SQLite 및 최근 전체 서비스 수집 기록 확인'
    return 'UNKNOWN','최근 전체 서비스 수집 기록 없음 또는 지연'
