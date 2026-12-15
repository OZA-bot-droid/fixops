"""Thirty fixed time buckets; never fabricate observations."""
WINDOWS=(15,60,360,1440,10080)
RANK={'UP':0,'REACHABLE':1,'UNKNOWN':2,'SLOW':3,'SEVERE':4,'WARNING':5,'DOWN':6}
def display_status(status,ms):
    if status not in RANK: return 'UNKNOWN'
    if status=='UP' and isinstance(ms,(int,float)):
        if ms>=3000:return 'SEVERE'
        if ms>=1000:return 'SLOW'
    return status

def buckets(rows,now,minutes):
    width=minutes*60//30; start=now-minutes*60
    out=[{'from':start+i*width,'to':start+(i+1)*width,'status':'UNKNOWN','count':0,'maxMs':None} for i in range(30)]
    for row in rows:
        ts,status,ms=row
        if not start<ts<=now:continue
        i=min(29,(ts-start-1)//width); b=out[i]; state=display_status(status,ms)
        if not b['count'] or RANK[state]>RANK[b['status']]:b['status']=state
        b['count']+=1
        if ms is not None:b['maxMs']=ms if b['maxMs'] is None else max(b['maxMs'],ms)
    return out
