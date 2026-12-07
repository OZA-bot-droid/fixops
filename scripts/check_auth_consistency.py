#!/usr/bin/env python3
"""Read-only FixOps auth consistency check. Python 3.10+, Docker Compose v2."""
import argparse
import json
import subprocess
import sys
import time
import uuid
from pathlib import Path

PREFIX = 'fixops:auth:active:'
SQL = '''BEGIN READ ONLY;
SET LOCAL statement_timeout = '30s';
SELECT row_to_json(q) FROM (
 SELECT a.id::text AS sid, a.member_id::text AS member_id,
 a.revoked, a.revoked_at IS NOT NULL AS has_revoked_at,
 EXTRACT(EPOCH FROM a.created_at)::float8 AS created,
 EXTRACT(EPOCH FROM a.expires_at)::float8 AS expiry,
 EXTRACT(EPOCH FROM statement_timestamp())::float8 AS observed,
 count(r.id) FILTER (WHERE NOT r.revoked AND r.expires_at > statement_timestamp()) AS active_tokens,
 count(r.id) FILTER (WHERE r.member_id IS DISTINCT FROM a.member_id) AS wrong_owner_tokens,
 count(r.id) FILTER (WHERE r.expires_at > a.expires_at) AS overlong_tokens,
 count(r.id) FILTER (WHERE NOT r.revoked) AS unrevoked_tokens
 FROM auth_sessions a LEFT JOIN refresh_sessions r ON r.auth_session_id=a.id
 GROUP BY a.id ORDER BY a.id LIMIT {limit}
) q;
COMMIT;'''
# EVAL_RO enforces read-only execution in Redis 7+. A single command reads type/value/TTL.
LUA = '''local out={} for _,k in ipairs(KEYS) do
 local t=redis.call('TYPE',k).ok
 if t=='none' then table.insert(out,{k,t,false,-2})
 elseif t=='string' then table.insert(out,{k,t,redis.call('GET',k),redis.call('PTTL',k)})
 else table.insert(out,{k,t,false,redis.call('PTTL',k)}) end
end return out'''

class CheckError(Exception): pass

class Compose:
    def __init__(self, args):
        self.args=args
        self.base=['docker','compose']
        if args.compose_file: self.base += ['-f',args.compose_file]
        if args.project: self.base += ['-p',args.project]
    def run(self, service, script, *args):
        try:
            p=subprocess.run(self.base+['exec','-T',service,'sh','-c',script,'check',*args],
                cwd=self.args.repo, capture_output=True, encoding='utf-8', errors='strict', timeout=self.args.timeout)
        except (OSError, subprocess.TimeoutExpired, UnicodeError) as e:
            raise CheckError(f'{service}: command unavailable or timed out ({type(e).__name__})') from None
        if p.returncode:
            # Do not echo stderr: Compose or clients may include environment values.
            raise CheckError(f'{service}: command failed (exit {p.returncode}); verify compose/service/credentials')
        return p.stdout
    def db(self):
        sql=SQL.format(limit=self.args.max_sessions+1)
        result=self.run(self.args.postgres_service,
            'test -n "$MEMBER_DB_PASSWORD" || exit 2; export PGPASSWORD="$MEMBER_DB_PASSWORD"; exec psql -X -qAt -v ON_ERROR_STOP=1 -h 127.0.0.1 -U "$1" -d "$2" -c "$3"',
            self.args.db_user,self.args.db_name,sql)
        try: rows=[json.loads(line) for line in result.splitlines() if line.strip()]
        except ValueError: raise CheckError('postgres: invalid query output') from None
        if len(rows)>self.args.max_sessions: raise CheckError('DB session limit exceeded; increase --max-sessions')
        return {r['sid']:r for r in rows}
    def redis(self,*args):
        raw=self.run(self.args.redis_service,
            'test -n "$REDIS_PASSWORD" || exit 2; export REDISCLI_AUTH="$REDIS_PASSWORD"; db="$1"; shift; exec redis-cli -n "$db" --json "$@"',
            str(self.args.redis_db),*args)
        try: return json.loads(raw)
        except ValueError: raise CheckError('redis: invalid response or Redis error') from None
    def keys(self):
        keys=set(); cursor='0'; pages=0
        while True:
            result=self.redis('SCAN',cursor,'MATCH',PREFIX+'*','COUNT','500')
            if not isinstance(result,list) or len(result)!=2 or not isinstance(result[1],list): raise CheckError('redis: invalid SCAN response')
            cursor=str(result[0]); keys.update(result[1]); pages+=1
            if len(keys)>self.args.max_sessions or pages>self.args.max_scan_pages: raise CheckError('Redis scan limit exceeded; increase limits')
            if cursor=='0': return keys
    def read_keys(self, keys):
        result={}; keys=sorted(keys)
        for i in range(0,len(keys),100):
            batch=keys[i:i+100]
            # argv cannot carry NUL; malformed keys still reported by classify without GET.
            batch=[k for k in batch if valid_sid(k.removeprefix(PREFIX))]
            if not batch: continue
            start=time.monotonic(); rows=self.redis('EVAL_RO',LUA,str(len(batch)),*batch); end=time.monotonic()
            if not isinstance(rows,list) or len(rows)!=len(batch): raise CheckError('redis: invalid EVAL_RO response')
            for row in rows:
                if not isinstance(row,list) or len(row)!=4 or row[0] not in batch or not isinstance(row[3],int): raise CheckError('redis: invalid key observation')
                result[row[0]]=(row[1],row[2],row[3],(start+end)/2)
            if not all(k in result for k in batch): raise CheckError('redis: incomplete key observation')
        return result

def valid_sid(s):
    try: return str(uuid.UUID(s))==s
    except (ValueError,AttributeError,TypeError): return False

def classify(db, scanned, observations, db_time, grace=30, tolerance=10):
    issues=[]
    def add(sid,code,severity): issues.append({'sid':sid,'code':code,'severity':severity})
    for key in scanned:
        sid=key.removeprefix(PREFIX)
        if not valid_sid(sid):
            # Avoid printing arbitrary key contents (could contain sensitive strings).
            import hashlib
            add('invalid:'+hashlib.sha256(key.encode()).hexdigest()[:16],'MALFORMED_REDIS_KEY','CRITICAL')
        elif sid not in db and observations.get(key,('none',))[0]!='none': add(sid,'REDIS_ORPHAN','CRITICAL')
    for sid,r in db.items():
        kind,owner,ttl,at=observations.get(PREFIX+sid,('none',None,-2,db_time))
        elapsed=max(0,at-db_time); remaining=r['expiry']-r['observed']-elapsed
        active=not r['revoked'] and remaining>0
        present=kind!='none' and ttl!=-2
        if present and kind!='string': add(sid,'REDIS_WRONG_TYPE','CRITICAL')
        if present and kind=='string' and owner!=r['member_id']: add(sid,'REDIS_OWNER_MISMATCH','CRITICAL')
        if present and ttl==-1: add(sid,'REDIS_NO_EXPIRY','CRITICAL')
        if r['revoked'] and present: add(sid,'REVOKED_REDIS_ACTIVE','CRITICAL')
        elif remaining<=-tolerance and present: add(sid,'EXPIRED_REDIS_ACTIVE','CRITICAL')
        elif active and not present:
            age=r['observed']-r['created']+elapsed
            if remaining>tolerance: add(sid,'ACTIVE_REDIS_MISSING','PENDING' if age<grace else 'WARNING')
        elif active and present and ttl>=0 and abs(ttl/1000-remaining)>tolerance: add(sid,'TTL_MISMATCH','WARNING')
        if r['revoked'] and r['unrevoked_tokens']: add(sid,'REVOKED_TOKEN_NOT_REVOKED','CRITICAL')
        if active and r['active_tokens']!=1 and remaining>tolerance: add(sid,'ACTIVE_TOKEN_COUNT','CRITICAL' if r['active_tokens']>1 else 'WARNING')
        if not r['revoked'] and remaining<=-tolerance and r['active_tokens'] and r['expiry']<r['observed']: add(sid,'EXPIRED_SESSION_ACTIVE_TOKEN','CRITICAL')
        if r['wrong_owner_tokens']: add(sid,'TOKEN_OWNER_MISMATCH','CRITICAL')
        if r['overlong_tokens']: add(sid,'TOKEN_EXPIRY_EXCEEDS_SESSION','CRITICAL')
        if r['revoked']!=r['has_revoked_at']: add(sid,'REVOKED_TIMESTAMP_MISMATCH','WARNING')
    return sorted(issues,key=lambda x:(x['sid'],x['code']))

def snapshot(client,args):
    start=time.monotonic(); db=client.db(); db_time=(start+time.monotonic())/2
    keys=client.keys(); wanted=keys|{PREFIX+s for s,r in db.items() if not r['revoked'] and r['expiry']>r['observed']}
    obs=client.read_keys(wanted)
    return {'db_sessions':len(db),'redis_scanned_keys':len(keys),'issues':classify(db,keys,obs,db_time,args.grace,args.ttl_tolerance)}

def compare(first,second):
    a={(i['sid'],i['code']):i for i in first['issues']}; b={(i['sid'],i['code']):i for i in second['issues']}
    persistent=[v for k,v in b.items() if k in a and v['severity']!='PENDING' and a[k]['severity']!='PENDING']
    uncertain=[v for k,v in b.items() if k not in a or v['severity']=='PENDING' or a[k]['severity']=='PENDING']
    resolved=[v for k,v in a.items() if k not in b]
    return persistent,uncertain,resolved

def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument('--repo',type=Path,default=Path(__file__).resolve().parent.parent)
    p.add_argument('--compose-file'); p.add_argument('--project'); p.add_argument('--postgres-service',default='postgres'); p.add_argument('--redis-service',default='redis')
    p.add_argument('--db-user',default='member_app'); p.add_argument('--db-name',default='member_db'); p.add_argument('--redis-db',type=int,default=0)
    p.add_argument('--grace',type=int,default=30); p.add_argument('--ttl-tolerance',type=int,default=10); p.add_argument('--recheck-delay',type=float,default=3)
    p.add_argument('--max-sessions',type=int,default=20000); p.add_argument('--max-scan-pages',type=int,default=2000); p.add_argument('--timeout',type=int,default=60)
    p.add_argument('--json-out',type=Path,help='Create a new report; contains session IDs, keep private')
    args=p.parse_args()
    if not args.repo.is_dir() or min(args.max_sessions,args.max_scan_pages,args.timeout)<1 or min(args.grace,args.ttl_tolerance,args.recheck_delay,args.redis_db)<0: p.error('invalid path or limits')
    try:
        client=Compose(args); print('READ-ONLY: scanning PostgreSQL and Redis (pass 1/2)',flush=True)
        a=snapshot(client,args); time.sleep(args.recheck_delay)
        print('READ-ONLY: rechecking (pass 2/2)',flush=True); b=snapshot(client,args)
        persistent,uncertain,resolved=compare(a,b)
        status='ISSUES' if persistent else 'RECHECK' if uncertain or resolved else 'PASS'
        report={'status':status,'first':a,'second':b,'persistent':persistent,'uncertain':uncertain,'resolved':resolved}
        print(f"{status}: DB sessions={b['db_sessions']}, Redis scanned keys={b['redis_scanned_keys']}; persistent={len(persistent)}, uncertain={len(uncertain)}, resolved={len(resolved)}")
        for label,items in [('PERSISTENT',persistent),('UNCERTAIN',uncertain),('RESOLVED',resolved)]:
            for i in items: print(label,i['severity'],i['code'],i['sid'])
        if args.json_out:
            with args.json_out.open('x',encoding='utf-8') as f: json.dump(report,f,ensure_ascii=False,indent=2)
        return {'PASS':0,'ISSUES':1,'RECHECK':3}[status]
    except (CheckError,OSError,ValueError,KeyError,TypeError) as e:
        print('CHECK FAILED: '+(str(e) if isinstance(e,CheckError) else type(e).__name__),file=sys.stderr); return 2

if __name__=='__main__': sys.exit(main())
