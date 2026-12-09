#!/usr/bin/env python3
"""Opt-in disposable real Docker authorization regression; never uses the normal Compose stack."""
import argparse
import base64
import hashlib
import io
import json
import os
from pathlib import Path
import re
import secrets
import subprocess
import tempfile
import time
import urllib.error
import urllib.request
import uuid
import zipfile

BASE = '7987bf391e0d80f22442de0d8de8c46187c44b5e'
ROOT = Path(__file__).resolve().parents[1]
ORIGIN = 'http://localhost:5173'


def require(condition, message):
    if not condition:
        raise RuntimeError(message)


def command(*args, **kwargs):
    return subprocess.run(args, check=True, **kwargs)


def git(*args):
    return command('git', *args, cwd=ROOT, stdout=subprocess.PIPE).stdout


def config(source, keys, password, redis_password, service_key):
    def key():
        return secrets.token_urlsafe(32)
    def encoded_key():
        return base64.b64encode(secrets.token_bytes(32)).decode()
    def db(name):
        return dict(DB_URL=f'jdbc:postgresql://postgres:5432/{name}_db', DB_USER='postgres', DB_PASSWORD=password)
    def port(n):
        return [f'127.0.0.1::{n}']
    work = dict(build={'context': str(source), 'dockerfile': 'workorder-service/Dockerfile'},
                environment=dict(db('workorder'), PORT='8083', MEMBER_SERVICE_URL='http://member:8081',
                    WORKORDER_AUTHZ_KEY=service_key, KAPT_SERVICE_KEY='', WORKORDER_GRPC_ENABLED='false',
                    WORKORDER_GRPC_SERVICE_KEY=key(), AI_WORKORDER_READ_KEY=key(), INVENTORY_WORKORDER_SERVICE_KEY=key(),
                    FIXOPS_MESSAGING_ENABLED='false'), ports=port(8083))
    return {'services': {
        'postgres': {'image': 'pgvector/pgvector:0.8.2-pg16-bookworm', 'environment': {'POSTGRES_PASSWORD': password},
                     'volumes': ['pg:/var/lib/postgresql/data']},
        'redis': {'image': 'redis:7.4-alpine', 'environment': {'REDIS_PASSWORD': redis_password},
                  'command': ['sh','-c','exec redis-server --maxmemory-policy noeviction --requirepass "$$REDIS_PASSWORD"'],
                  'volumes': ['redisdata:/data']},
        'member': {'build': {'context': str(source/'member-service')}, 'ports': port(8081),
                   'environment': dict(db('member'), PORT='8081', REDIS_HOST='redis', REDIS_PORT='6379',
                        REDIS_PASSWORD=redis_password, JWT_PRIVATE_KEY_PATH='/app/keys/private_key.pem',
                        JWT_PUBLIC_KEY_PATH='/app/keys/public_key.pem', WORKORDER_AUTHZ_KEY=service_key,
                        ASSET_AUTHZ_KEY=key(), ASSET_PROVISION_KEY=key(), INVENTORY_AUTHZ_KEY=key(), AI_AUTHZ_KEY=key(),
                        MEMBER_UNIT_INTERNAL_KEY=encoded_key(), ROSTER_ENCRYPTION_KEY=encoded_key(), ROSTER_LOOKUP_KEY=encoded_key(),
                        VERIFICATION_HASH_KEY=encoded_key(), VERIFICATION_PROVIDER='disabled', VERIFICATION_EMAIL_PROVIDER='disabled',
                        VERIFICATION_SMS_PROVIDER='disabled', AUTH_ALLOWED_ORIGINS=ORIGIN, AUTH_COOKIE_SECURE='false',
                        KAPT_CATALOG_SYNC_ENABLED='false', FIXOPS_MESSAGING_ENABLED='false', FIXOPS_NOTIFICATION_CONSUMER_ENABLED='false',
                        FIXOPS_AUTH_CONSISTENCY_ENABLED='false', FIXOPS_AUTH_CONSISTENCY_REPAIR_ENABLED='false',
                        SPRING_PROFILES_ACTIVE='default'), 'volumes': [f'{keys}:/app/keys:ro']},
        'workorder': work, 'workorder_b': json.loads(json.dumps(work))},
        'volumes': {'pg': {}, 'redisdata': {}}}


class Suite:
    def __init__(self, directory, context):
        self.directory = directory
        self.project = 'fixops-e9-'+uuid.uuid4().hex[:12]
        self.env = {k:v for k,v in os.environ.items() if not k.upper().startswith(('COMPOSE_', 'DOCKER_HOST', 'DOCKER_CONTEXT', 'DOCKER_TLS', 'DOCKER_CERT_PATH'))}
        self.docker = ['docker','--context',context]
        self.compose = self.docker+['compose','--project-name',self.project,'--project-directory',str(directory), '--env-file',str(directory/'empty.env'),'-f',str(directory/'compose.json')]
        self.password, self.redis_password, self.key = (secrets.token_hex(32) for _ in range(3))
        self.urls = {}
        self.opener = urllib.request.build_opener(urllib.request.ProxyHandler({}), NoRedirect())

    def dc(self,*args, capture=False, stdin=None):
        return command(*self.compose,*args,env=self.env,cwd=self.directory,input=stdin,text=True,
                       stdout=subprocess.PIPE if capture else None).stdout

    def sql(self,db,statement):
        return self.dc('exec','-T','postgres','psql','-X','-qAt','-v','ON_ERROR_STOP=1','-U','postgres','-d',db, capture=True,stdin=statement).strip()

    def redis(self,*args):
        return self.dc('exec','-T','redis','sh','-c','REDISCLI_AUTH="$REDIS_PASSWORD" exec redis-cli --raw "$@"','redis-cli',*args,capture=True).strip()

    def http(self,service,path,expected,method='GET',token=None,body=None,headers=None):
        h={'Origin':ORIGIN,'X-FixOps-CSRF':'1','Accept':'application/json'}
        if token: h['Authorization']='Bearer '+token
        if headers: h.update(headers)
        if body is not None: h['Content-Type']='application/json'
        req=urllib.request.Request(self.urls[service]+path, data=None if body is None else json.dumps(body).encode(),headers=h,method=method)
        try:
            with self.opener.open(req,timeout=20) as response: status,raw=response.status,response.read()
        except urllib.error.HTTPError as ex: status,raw=ex.code,ex.read()
        require(status==expected,f'{service} {method} {path}: expected {expected}, got {status}')
        try: result=json.loads(raw)
        except ValueError: raise RuntimeError(f'{service} {path}: non-JSON response') from None
        if expected in (200,201): require(result.get('success') is True,f'{service} {path}: missing success envelope')
        return result

    def wait(self, label, probe, timeout=180):
        deadline=time.monotonic()+timeout
        while time.monotonic()<deadline:
            try:
                if probe(): return
            except (OSError,RuntimeError,subprocess.CalledProcessError): pass
            time.sleep(2)
        raise RuntimeError(label+' did not become ready')

    def ready(self,service):
        with self.opener.open(self.urls[service]+'/actuator/health',timeout=4) as response:
            return json.load(response).get('status')=='UP'

    def connect(self,service,port):
        address=self.dc('port',service,str(port),capture=True).strip()
        require(re.fullmatch(r'127\.0\.0\.1:[0-9]+',address), 'Expected loopback-only published port')
        self.urls[service]='http://'+address
        self.wait(service,lambda:self.ready(service))

    def snapshot(self):
        # Whole rows of booking-related tables, including history and idempotent response.
        tables=('work_order','maintenance_schedule','schedule_proposal','booking_idempotency','work_order_history','work_order_assignment_history','notification_event_outbox')
        statement='BEGIN ISOLATION LEVEL REPEATABLE READ READ ONLY;\n'+'\n'.join(f"SELECT '{t}',coalesce(jsonb_agg(to_jsonb(t) ORDER BY id),'[]'::jsonb) FROM {t} t;" for t in tables)+'\nCOMMIT;'
        return hashlib.sha256(self.sql('workorder_db',statement).encode()).hexdigest()

    def login(self,email,pw):
        result=self.http('member','/members/login',200,'POST',body={'email':email,'password':pw})['data']
        sid=str(uuid.UUID(result['sessionId']))
        token=result['accessToken']
        require(isinstance(token,str) and token.count('.')==2,'Missing JWT')
        return token,sid

    def complete(self,node,token,status,key='e9-replay'):
        return self.http(node,'/schedules/2/complete',status,'POST',token,headers={'Idempotency-Key':key})

    def denied(self,token,status,snapshot,label):
        for node in ('workorder','workorder_b'):
            self.http(node,'/work-orders/1/schedules',status,token=token)
            self.complete(node,token,status)
            self.complete(node,token,status,'e9-denied-'+uuid.uuid4().hex)
        require(self.snapshot()==snapshot,label+': WorkOrder database changed on denied request')
        print('PASS:',label,flush=True)

    def exercise(self):
        self.dc('up','-d','postgres','redis')
        self.wait('PostgreSQL',lambda:self.sql('postgres','select 1')=='1')
        self.wait('Redis',lambda:self.redis('PING')=='PONG')
        for name in ('member_db','workorder_db'): self.sql('postgres','CREATE DATABASE '+name+';')
        self.dc('up','-d','--build','member','workorder','workorder_b')
        for name,port in [('member',8081),('workorder',8083),('workorder_b',8083)]: self.connect(name,port)
        pw=secrets.token_urlsafe(32)
        owner=self.http('member','/members/signup',201,'POST',body={'email':'owner@example.test','password':pw,'name':'Fixture Owner'})['data']['id']
        tech=self.http('member','/members/signup',201,'POST',body={'email':'tech@example.test','password':pw,'name':'Fixture Technician'})['data']['id']
        require(type(owner) is int and type(tech) is int and owner>0 and tech>0 and owner!=tech,'Invalid fixture member IDs')
        self.sql('member_db',f"""BEGIN;
UPDATE members SET email_verified=true WHERE id IN ({owner},{tech});
INSERT INTO organizations(id,applicant_id,name,kind,status) VALUES(20,{owner},'Fixture factory','FACTORY','ACTIVE');
INSERT INTO organization_members(organization_id,member_id,role,status) VALUES(20,{owner},'ADMIN','ACTIVE'),(20,{tech},'TECHNICIAN','ACTIVE');
COMMIT;""")
        self.sql('workorder_db',f"""BEGIN;
INSERT INTO work_order(id,organization_id,title,complex_id,location_id,reported_by,assigned_to,status,booking_owner_role) VALUES(1,20,'Fixture',NULL,40,{owner},{tech},'ASSIGNED','ADMIN');
INSERT INTO maintenance_schedule(id,work_order_id,technician_id,requested_by,start_at,end_at,status,confirmed_at) VALUES(2,1,{tech},{owner},now()-interval '2 hours',now()-interval '1 hour','CONFIRMED',now()-interval '3 hours');
COMMIT;""")
        token,sid=self.login('tech@example.test',pw)
        redis_key='fixops:auth:active:'+sid
        require(self.redis('GET',redis_key)==str(tech),'Login did not create Redis session')
        for node in ('workorder','workorder_b'): self.http(node,'/work-orders/1/schedules',200,token=token)
        self.complete('workorder',token,200)
        self.complete('workorder_b',token,200)
        require(self.sql('workorder_db','SELECT status FROM maintenance_schedule WHERE id=2;')=='COMPLETED','Positive completion did not persist')
        require(self.sql('workorder_db',"SELECT count(*) FROM booking_idempotency WHERE work_order_id=1 AND request_key='e9-replay' AND response_status=200;")=='1','Expected exactly one persisted replay record')
        snapshot=self.snapshot()
        self.denied(None,401,snapshot,'Missing JWT')
        head,claims,signature=token.split('.')
        forged='.'.join((head,claims,('A' if signature[0]!='A' else 'B')+signature[1:]))
        self.denied(forged,401,snapshot,'Invalid JWT signature')
        scope={'organizationId':20,'complexId':None,'locationId':40,'operation':'BOOKING_APPROVE'}
        decision=self.http('member','/internal/authorization/booking-operation/check',200,'POST',token,scope,{'X-FixOps-Service':'workorder','X-FixOps-Service-Key':self.key})['data']
        require(decision.get('allowed') is True and decision.get('memberId')==tech and decision.get('operation')=='BOOKING_APPROVE','Unexpected positive authorization contract')
        self.http('member','/internal/authorization/booking-operation/check',403,'POST',token,scope,{'X-FixOps-Service':'workorder','X-FixOps-Service-Key':'forged'})
        require(self.snapshot()==snapshot,'Forged key changed WorkOrder DB')
        # Deliberately isolate Redis-only revocation from full membership lifecycle.
        require(self.redis('DEL',redis_key)=='1','Redis session did not exist')
        self.denied(token,401,snapshot,'Redis session deleted, same JWT')
        token,sid=self.login('tech@example.test',pw)
        redis_key='fixops:auth:active:'+sid
        # DB-only fault injection isolates live grant recheck while retaining valid JWT/SID.
        self.sql('member_db',f"UPDATE organization_members SET status='INACTIVE' WHERE organization_id=20 AND member_id={tech};")
        require(self.redis('GET',redis_key)==str(tech),'Expected valid Redis session during isolated grant revocation')
        self.denied(token,403,snapshot,'Live organization grant revoked with active SID')
        self.sql('member_db',f"UPDATE organization_members SET status='ACTIVE' WHERE organization_id=20 AND member_id={tech};")
        self.complete('workorder',token,200)
        self.complete('workorder_b',token,200)
        require(self.snapshot()==snapshot,'Replay changed DB after grant restoration')
        self.dc('stop','member')
        self.denied(token,503,snapshot,'Member stopped: fail closed')
        self.dc('start','member')
        self.connect('member',8081)
        for node in ('workorder','workorder_b'):
            self.http(node,'/work-orders/1/schedules',200,token=token)
            self.complete(node,token,200)
        require(self.snapshot()==snapshot,'Replay changed DB after Member recovery')
        print('PASS: Member recovery',flush=True)
        # Actual production membership API also revokes associated sessions.
        self.http('member','/organizations/20/members/me',200,'DELETE',token)
        require(self.sql('member_db',f'SELECT status FROM organization_members WHERE organization_id=20 AND member_id={tech};')=='INACTIVE','Membership API did not revoke membership')
        require(self.redis('EXISTS',redis_key)=='0','Membership API did not revoke Redis SID')
        require(self.sql('member_db',f"SELECT revoked FROM auth_sessions WHERE id='{sid}'::uuid;")=='t','Membership API did not revoke DB session')
        self.denied(token,401,snapshot,'Actual membership leave API revoked session')
        print('PASS: E-stage 9 Docker authorization regression',flush=True)


class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self,*args,**kwargs): return None


def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--run-isolated',action='store_true',required=True)
    parser.add_argument('--docker-context',default='default',choices=['default','desktop-linux'])
    args=parser.parse_args()
    # Only local Docker contexts; no inherited remote Docker endpoint.
    with tempfile.TemporaryDirectory(prefix='fixops-e9-') as temp:
        directory=Path(temp); suite=Suite(directory,args.docker_context)
        endpoint=command(*suite.docker,'context','inspect',args.docker_context,'--format','{{.Endpoints.docker.Host}}',env=suite.env,stdout=subprocess.PIPE,text=True).stdout.strip()
        require(endpoint.startswith(('unix://','npipe://')),'Refusing non-local Docker endpoint')
        os_type=command(*suite.docker,'info','--format','{{.OSType}}',env=suite.env,stdout=subprocess.PIPE,text=True).stdout.strip()
        require(os_type=='linux','Docker Linux containers are required')
        require(git('merge-base','--is-ancestor',BASE,'HEAD')==b'','Baseline is not an ancestor')
        # Build the exact verified baseline, excluding all local .env and untracked credentials.
        source=directory/'source';source.mkdir()
        archive=git('archive','--format=zip',BASE,'member-service','workorder-service','contracts/proto','scripts/GenerateJwtKeys.java')
        with zipfile.ZipFile(io.BytesIO(archive)) as z: z.extractall(source)
        keys=directory/'keys'
        command('java',str(source/'scripts/GenerateJwtKeys.java'),str(keys),cwd=directory)
        # Container runs as a non-root app user. Parent temporary directory is private.
        for path in keys.iterdir(): path.chmod(0o644)
        (directory/'empty.env').write_text('',encoding='utf-8')
        (directory/'compose.json').write_text(json.dumps(config(source,keys,suite.password,suite.redis_password,suite.key)),encoding='utf-8')
        print('Isolated project:',suite.project,flush=True)
        try:
            suite.dc('config','--quiet')
            suite.exercise()
        finally:
            # Never use global prune or the existing FixOps project.
            suite.dc('down','--volumes','--remove-orphans','--rmi','local')


if __name__=='__main__': main()
