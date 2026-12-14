import os, json, time, re, math, urllib.parse, urllib.request, concurrent.futures, threading
from collections import defaultdict
BASE=os.getenv('JAEGER_QUERY_URL','http://jaeger:16686').rstrip('/')
LOCK=threading.Lock(); CACHE={}; LIMIT=100
# Never expose arbitrary span attributes, operation names, events, SQL or payloads.
NAME=re.compile(r'^(?:fixops-)?(?:gateway|member|asset|workorder|inventory|ai|mcp)(?:-service|-server)?$')
HEX=re.compile(r'^[0-9a-fA-F]{16,32}$')
def get(path,params=None):
 from monitor import request
 _,raw=request(BASE+path+('?' + urllib.parse.urlencode(params) if params else ''))
 return json.loads(raw)['data']
def safe_service(s): return s if isinstance(s,str) and NAME.fullmatch(s) else 'other'
def normalize(trace):
 tid=trace.get('traceID','')
 if not HEX.fullmatch(tid): return None
 spans=[]; processes=trace.get('processes',{})
 for s in trace.get('spans',[])[:500]:
  sid=s.get('spanID',''); start=s.get('startTime'); duration=s.get('duration')
  if not HEX.fullmatch(sid) or not isinstance(start,int) or not isinstance(duration,int) or duration<0: continue
  tags={t.get('key'):t.get('value') for t in s.get('tags',[]) if isinstance(t,dict)}
  kind=tags.get('span.kind',''); kind=kind if kind in ('server','client','producer','consumer','internal') else 'unknown'
  code=tags.get('http.response.status_code',tags.get('http.status_code'))
  error=tags.get('error') is True or tags.get('otel.status_code')=='ERROR' or (str(code).isdigit() and 500<=int(code)<=599)
  parent=next((r.get('spanID') for r in s.get('references',[]) if r.get('refType')=='CHILD_OF' and r.get('traceID')==tid and HEX.fullmatch(r.get('spanID',''))),None)
  spans.append(dict(id=sid,parent=parent,service=safe_service(processes.get(s.get('processID'),{}).get('serviceName')),kind=kind,start=start,duration=duration,error=error))
 if not spans:return None
 origin=min(s['start'] for s in spans); total=max(s['start']+s['duration'] for s in spans)-origin
 for s in spans:s['offsetMs']=round((s.pop('start')-origin)/1000,2);s['ms']=round(s.pop('duration')/1000,2)
 spans.sort(key=lambda s:s['offsetMs']); return dict(id=tid,start=origin//1000000,ms=round(total/1000,2),error=any(s['error'] for s in spans),spans=spans)
def aggregate(traces):
 groups=defaultdict(list); edges=defaultdict(list)
 for t in traces:
  byid={s['id']:s for s in t['spans']}
  for s in t['spans']:
   if s['kind']=='server':groups[s['service']].append(s)
   p=byid.get(s['parent']);
   if p and p['service']!=s['service'] and s['kind'] in ('server','consumer'):edges[(p['service'],s['service'])].append(s)
 def stats(rows):
  v=sorted(s['ms'] for s in rows);return dict(count=len(v),avg=round(sum(v)/len(v),2),p95=v[math.ceil(.95*len(v))-1],errors=sum(s['error'] for s in rows))
 return [dict(service=k,**stats(v)) for k,v in sorted(groups.items())],[dict(source=k[0],target=k[1],**stats(v)) for k,v in sorted(edges.items())]
def query(minutes):
 now=int(time.time()*1e6); services=[s for s in get('/api/services') if isinstance(s,str) and NAME.fullmatch(s)][:12]
 def fetch(service):return get('/api/traces',{'service':service,'start':now-minutes*60*1000000,'end':now,'limit':LIMIT})
 raw={}; failed=0; capped=False
 with concurrent.futures.ThreadPoolExecutor(max_workers=12) as pool:
  jobs=[pool.submit(fetch,s) for s in services]
  for job in jobs:
   try:
    rows=job.result();capped|=len(rows)>=LIMIT
    for t in rows:
     if t.get('traceID') not in raw or len(t.get('spans',[]))>len(raw[t['traceID']].get('spans',[])):raw[t['traceID']]=t
   except Exception:failed+=1
 traces=[t for r in raw.values() if (t:=normalize(r))];traces.sort(key=lambda t:t['start'],reverse=True)
 performance,edges=aggregate(traces)
 return dict(state='partial' if failed else 'ok',minutes=minutes,services=services,failed=failed,capped=capped,count=len(traces),errors=sum(t['error'] for t in traces),slow=sum(t['ms']>=1000 for t in traces),performance=performance,edges=edges,traces=traces[:50],generatedAt=int(time.time()))
def snapshot(minutes):
 with LOCK:
  old=CACHE.get(minutes)
  if old and time.monotonic()-old[0]<30:return old[1]
  try: result=query(minutes)
  except Exception:result={'state':'unavailable','minutes':minutes,'services':[],'traces':[],'performance':[],'edges':[]}
  CACHE[minutes]=(time.monotonic(),result);return result
