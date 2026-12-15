import base64, concurrent.futures, datetime as dt, json, os, socket, sqlite3, threading, time, urllib.request, urllib.error
import sys, urllib.parse
sys.modules.setdefault("monitor", sys.modules[__name__])
import observability
import health_checks, history
# FIXOPS_V24
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

DB=os.getenv('MONITOR_DB','/data/monitor.db')
INTERVAL=30
TARGETS={
 'gateway':('http','http://gateway:8080/actuator/health'), 'member':('http','http://member:8081/actuator/health'),
 'asset':('http','http://asset:8082/actuator/health'), 'workorder':('http','http://workorder:8083/actuator/health'),
 'inventory':('http','http://inventory:8084/actuator/health'), 'ai':('http','http://ai:8085/health/ready'),
 'mcp':('mcp','http://mcp:8090/mcp'), 'frontend':('frontend','http://frontend:8080/'),
 'postgres':('postgres',('postgres',5432)), 'redis':('redis',('redis',6379)),
 'rabbitmq':('rabbit','http://rabbitmq:15672/api/queues/fixops'),
 # FIXOPS_V23_INFRA
 'jaeger':('jaeger',os.getenv('JAEGER_QUERY_URL','http://jaeger:16686').rstrip('/')+'/api/v3/services'),
 'otel-collector':('collector','http://otel-collector:13133/'),
 'monitoring':('monitoring',None)}
class NoRedirect(urllib.request.HTTPRedirectHandler):
 def redirect_request(self,*args,**kwargs): return None
OPENER=urllib.request.build_opener(urllib.request.ProxyHandler({}),NoRedirect())
def request(url,headers=None):
 with OPENER.open(urllib.request.Request(url,headers=headers or {}),timeout=3) as r:
  return r.status,r.read(2_000_000)
def probe(item):
 name,(kind,target)=item; start=time.monotonic(); extra={}; status='UNKNOWN'; detail='확인 불가'
 try:
  if kind=='monitoring':
   status,detail=health_checks.monitoring(connect,int(time.time()))
  elif kind in ('mcp','frontend','postgres','redis','collector'):
   status,detail=getattr(health_checks,kind)(target)
  elif kind=='tcp':
   with socket.create_connection(target,timeout=3): pass
   status,detail='REACHABLE','TCP 연결 가능 · 업무 정상 여부 미검증'
  elif kind=='jaeger':
   _,body=request(target); data=json.loads(body)
   if not isinstance(data,dict) or not isinstance(data.get('services'),list): raise ValueError('invalid Jaeger response')
   status,detail='UP','Jaeger Query API v3 응답 정상'
  elif kind=='rabbit':
   password=os.getenv('RABBITMQ_PASSWORD','')
   if not password: raise ValueError('missing credentials')
   auth=base64.b64encode((os.getenv('RABBITMQ_USER','fixops_local')+':'+password).encode()).decode()
   _,body=request(target,{'Authorization':'Basic '+auth}); rows=json.loads(body)
   if not isinstance(rows,list): raise ValueError('invalid response')
   extra={'queued':sum(int(x.get('messages_ready',0)) for x in rows),'unacked':sum(int(x.get('messages_unacknowledged',0)) for x in rows),'dlq':sum(int(x.get('messages',0)) for x in rows if 'dlq' in x.get('name','').lower())}
   status='WARNING' if extra['dlq'] else 'UP'; detail='DLQ 메시지 존재' if extra['dlq'] else '관리 API 응답 정상'
  else:
   _,body=request(target)
   if kind=='web': status,detail='REACHABLE','HTTP 페이지 접근 가능'
   else:
    health=json.loads(body).get('status')
    if health=='UP': status,detail='UP','Health 응답 정상'
    elif health in ('DOWN','OUT_OF_SERVICE'): status,detail='DOWN','Health 장애 응답'
 except urllib.error.HTTPError as e:
  if e.code>=500: status,detail='DOWN',f'HTTP {e.code}'
  else: status,detail='UNKNOWN',f'HTTP {e.code} · 상태 미확인'
 except health_checks.subprocess.TimeoutExpired: status,detail='DOWN','SQL 검사 시간 초과'
 except (OSError,urllib.error.URLError): status,detail='DOWN','연결 실패 또는 시간 초과'
 except (ValueError,TypeError,AttributeError): status,detail='UNKNOWN','설정 또는 응답 확인 필요'
 return name,status,round((time.monotonic()-start)*1000),detail,extra

@__import__("contextlib").contextmanager
def connect():
 c=sqlite3.connect(DB,timeout=10); c.row_factory=sqlite3.Row
 try:
  with c: yield c
 finally: c.close()

def init():
 with connect() as c:
  c.executescript('''CREATE TABLE IF NOT EXISTS samples(ts INTEGER,name TEXT,status TEXT,ms INTEGER,detail TEXT,extra TEXT,PRIMARY KEY(ts,name)); CREATE TABLE IF NOT EXISTS incidents(id INTEGER PRIMARY KEY,name TEXT,started INTEGER,ended INTEGER,status TEXT); CREATE UNIQUE INDEX IF NOT EXISTS one_open ON incidents(name) WHERE ended IS NULL;''')

def record(rows,now):
 with connect() as c:
  for name,status,ms,detail,extra in rows:
   prev=c.execute('SELECT status,ts FROM samples WHERE name=? ORDER BY ts DESC LIMIT 1',(name,)).fetchone()
   c.execute('INSERT OR REPLACE INTO samples VALUES(?,?,?,?,?,?)',(now,name,status,ms,detail,json.dumps(extra)))
   # Two consecutive bad samples; unknown or TCP-only does not prove recovery.
   if status in ('DOWN','WARNING') and prev and prev['status'] in ('DOWN','WARNING') and now-prev['ts']<=INTERVAL*3:
    c.execute('INSERT OR IGNORE INTO incidents(name,started,status) VALUES(?,?,?)',(name,prev['ts'],status))
    c.execute("UPDATE incidents SET status='DOWN' WHERE name=? AND ended IS NULL AND ?='DOWN'",(name,status))
   elif status=='UP' and prev and prev['status']=='UP' and now-prev['ts']<=INTERVAL*3:
    c.execute('UPDATE incidents SET ended=? WHERE name=? AND ended IS NULL',(now,name))
   elif status=='REACHABLE' and TARGETS[name][0] in ('tcp','web','postgres','redis') and prev and prev['status']=='REACHABLE' and now-prev['ts']<=INTERVAL*3:
    c.execute('UPDATE incidents SET ended=? WHERE name=? AND ended IS NULL',(now,name))
  c.execute('DELETE FROM samples WHERE ts<?',(now-8*86400,)); c.execute('DELETE FROM incidents WHERE ended IS NOT NULL AND ended<?',(now-30*86400,))

def collect():
 while True:
  start=time.monotonic()
  try:
   with concurrent.futures.ThreadPoolExecutor(max_workers=12) as ex: rows=list(ex.map(probe,TARGETS.items()))
   record(rows,int(time.time()))
  except Exception: print('collection failed',flush=True)
  time.sleep(max(1,INTERVAL-(time.monotonic()-start)))

def snapshot(minutes=15):
 now=int(time.time()); since=now-7*86400
 with connect() as c:
  services=[]
  for name in TARGETS:
   row=c.execute('SELECT * FROM samples WHERE name=? ORDER BY ts DESC LIMIT 1',(name,)).fetchone()
   if row and now-row['ts']<=90: services.append(dict(row)|{'extra':json.loads(row['extra'])})
   else: services.append({'name':name,'status':'UNKNOWN','ms':None,'detail':'최신 수집 자료 없음','ts':None,'extra':{}})
  for service in services:
   rows=c.execute('SELECT ts,status,ms FROM samples WHERE name=? AND ts>? AND ts<=? ORDER BY ts',(service['name'],now-minutes*60,now)).fetchall()
   service['history']=history.buckets(rows,now,minutes)
  counts=dict(c.execute("SELECT status,count(*) FROM samples WHERE ts>=? AND name IN ('gateway','member','asset','workorder','inventory','ai','rabbitmq') GROUP BY status",(now-86400,)).fetchall())
  valid=sum(counts.get(k,0) for k in ('UP','DOWN','WARNING'))
  incidents=[dict(r) for r in c.execute('SELECT * FROM incidents WHERE ended IS NULL OR started>=? OR ended>=? ORDER BY (ended IS NULL) DESC,started DESC LIMIT 100',(since,since))]
  active=c.execute('SELECT count(*) FROM incidents WHERE ended IS NULL').fetchone()[0]
  mttr=c.execute('SELECT avg(ended-started) FROM incidents WHERE ended>=?',(since,)).fetchone()[0]
  trend=[dict(r) for r in c.execute("SELECT date(started,'unixepoch','+9 hours') day,count(*) count FROM incidents WHERE started>=? GROUP BY day ORDER BY day",(since,))]
 return {'services':services,'active':active,'availability':round(100*(counts.get('UP',0)+counts.get('WARNING',0))/valid,2) if valid else None,'validSamples':valid,'unknownSamples':counts.get('UNKNOWN',0),'mttr':round(mttr/60,1) if mttr is not None else None,'incidents':incidents,'trend':trend,'generatedAt':now,'historyMinutes':minutes}

def authorize(header):
 if not header or not header.startswith('Bearer ') or len(header)>8192: return 401
 try:
  _,body=request('http://gateway:8080/api/members/me',{'Authorization':header}); user=json.loads(body).get('data')
  return 200 if isinstance(user,dict) and user.get('platformAdmin') is True and user.get('accountType','PERSONAL')=='PERSONAL' else 403
 except urllib.error.HTTPError as e: return e.code if e.code in (401,403) else 503
 except Exception: return 503
class Handler(BaseHTTPRequestHandler):
 def log_message(self,*args): pass
 def do_GET(self):
  path=urllib.parse.urlsplit(self.path)
  if path.path not in ('/api/platform/monitoring','/api/platform/monitoring/observability'): return self.send_json(404,{'error':'NOT_FOUND'})
  code=authorize(self.headers.get('Authorization'))
  if code!=200: return self.send_json(code,{'error':'ACCESS_DENIED' if code<500 else 'AUTH_UNAVAILABLE'})
  try:
   if path.path.endswith('/observability'):
    minutes=urllib.parse.parse_qs(path.query).get('minutes',['60'])[0]
    if minutes not in ('15','60','360'):return self.send_json(400,{'error':'INVALID_WINDOW'})
    return self.send_json(200,{'data':observability.snapshot(int(minutes))})
   minutes=urllib.parse.parse_qs(path.query).get('minutes',['15'])[0]
   if minutes not in tuple(str(x) for x in history.WINDOWS):return self.send_json(400,{'error':'INVALID_WINDOW'})
   self.send_json(200,{'data':snapshot(int(minutes))})
  except Exception: self.send_json(503,{'error':'MONITOR_UNAVAILABLE'})
 def send_json(self,code,value):
  body=json.dumps(value,ensure_ascii=False).encode(); self.send_response(code); self.send_header('Content-Type','application/json; charset=utf-8'); self.send_header('Cache-Control','no-store'); self.send_header('Content-Length',str(len(body))); self.end_headers(); self.wfile.write(body)
if __name__=='__main__':
 init(); threading.Thread(target=collect,daemon=True).start(); ThreadingHTTPServer(('0.0.0.0',8095),Handler).serve_forever()
