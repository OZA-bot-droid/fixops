#!/usr/bin/env python3
"""Opt-in, disposable Docker integration test. No existing compose, .env or volumes used."""
import argparse, json, os, re, secrets, shutil, socket, subprocess, sys, tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent

def run(args, **kwargs):
    return subprocess.run(args, check=True, **kwargs)

def main():
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument('--run', action='store_true', help='explicitly permit disposable containers and fault injection')
    a = ap.parse_args()
    if not a.run:
        ap.print_help(); return 2
    member = ROOT / 'member-service'
    migration = member / 'src/main/resources/db/migration/V19__direct_resident_applications.sql'
    if not migration.is_file() or any(not (member/'src/main/java/com/fixops/member/service'/f).is_file() for f in ('ResidentExitService.java','DirectResidentApplicationService.java','DirectResidentReviewService.java','RosterService.java')):
        print('Apply v5.8.4 through v5.8.7 first; place scripts in the FixOps repository.', file=sys.stderr); return 2
    services = member/'src/main/java/com/fixops/member/service'
    for file, marker in [('DirectResidentReviewService.java','DIRECT_RESIDENT_REUSE'), ('RosterService.java','e.name is distinct from s.resident_name'), ('ResidentEnrollmentService.java','DIRECT_RESIDENT_SUPERSEDED')]:
        path = services/file
        if not path.is_file() or marker not in path.read_text(encoding='utf-8-sig'):
            print('Missing v5.8.6 implementation marker: '+file, file=sys.stderr); return 2
    docker = shutil.which('docker'); gradle = shutil.which('gradle') or shutil.which('gradle.bat')
    if not docker or not gradle:
        print('Docker Compose and Gradle are required.', file=sys.stderr); return 2
    nonce = secrets.token_hex(10); project = 'fixops-resident-it-' + nonce
    dbname = 'fixops_it_' + nonce; pgpass = secrets.token_hex(24); rpass = secrets.token_hex(24)
    # Explicit random loopback ports remain stable across stop/start. A bind race fails setup.
    with socket.socket() as pg_sock, socket.socket() as r_sock:
        pg_sock.bind(("127.0.0.1",0)); r_sock.bind(("127.0.0.1",0))
        pg_port=pg_sock.getsockname()[1]; redis_port=r_sock.getsockname()[1]
    # Strip any ambient Compose configuration, and never read the repository .env.
    env = {k:v for k,v in os.environ.items() if not k.upper().startswith(('COMPOSE_', 'FIXOPS_IT_'))}
    with tempfile.TemporaryDirectory(prefix='fixops-resident-it-') as d:
        p = Path(d); config = p/'compose.json'; empty = p/'empty.env'; empty.write_text('')
        config.write_text(json.dumps({'services': {
            'postgres': {'image':'pgvector/pgvector:0.8.2-pg16-bookworm', 'environment':{'POSTGRES_USER':'fixops_it','POSTGRES_PASSWORD':pgpass,'POSTGRES_DB':dbname}, 'ports':[f'127.0.0.1:{pg_port}:5432'], 'healthcheck':{'test':['CMD-SHELL','pg_isready -U fixops_it -d '+dbname],'interval':'2s','timeout':'3s','retries':40}, 'volumes':['pgdata:/var/lib/postgresql/data']},
            'redis': {'image':'redis:7.4-alpine','environment':{'REDIS_PASSWORD':rpass},'command':['sh','-c','exec redis-server --appendonly yes --appendfsync always --requirepass "$$REDIS_PASSWORD"'], 'ports':[f'127.0.0.1:{redis_port}:6379'],'healthcheck':{'test':['CMD-SHELL','REDISCLI_AUTH="$$REDIS_PASSWORD" redis-cli ping | grep -q PONG'],'interval':'2s','timeout':'3s','retries':40},'volumes':['redisdata:/data']}
        },'volumes':{'pgdata':{},'redisdata':{}}}), encoding='utf-8')
        compose = [docker,'compose','--env-file',str(empty),'-f',str(config),'-p',project]
        def dc(*args, **kw): return run(compose+list(args),cwd=p,env=env,**kw)
        def port(service, target):
            out=dc('port',service,str(target),capture_output=True,text=True).stdout.strip()
            m=re.fullmatch(r'127\.0\.0\.1:(\d+)',out)
            if not m or int(m.group(1)) != (pg_port if service=='postgres' else redis_port): raise RuntimeError('Expected a unique localhost published port')
            return m.group(1)
        code=1
        try:
            print('Starting isolated project '+project,flush=True)
            dc('up','-d','--wait','--wait-timeout','120')
            dc('exec','-T','postgres','psql','-v','ON_ERROR_STOP=1','-U','fixops_it','-d',dbname,'-c',f"CREATE SCHEMA fixops_it_guard; CREATE TABLE fixops_it_guard.marker(nonce text NOT NULL); INSERT INTO fixops_it_guard.marker VALUES ('{nonce}');",stdout=subprocess.DEVNULL)
            dc('exec','-T','redis','sh','-c','REDISCLI_AUTH="$REDIS_PASSWORD" redis-cli SET fixops:it:guard '+nonce,stdout=subprocess.DEVNULL)
            # Marker is outside public schema so Flyway can initialize an empty public schema.
            tenv=env | {'FIXOPS_IT_NONCE':nonce,'FIXOPS_IT_PG_PORT':port('postgres',5432),'FIXOPS_IT_REDIS_PORT':port('redis',6379),'FIXOPS_IT_PG_PASSWORD':pgpass,'FIXOPS_IT_REDIS_PASSWORD':rpass,'FIXOPS_IT_COMPOSE_FILE':str(config),'FIXOPS_IT_COMPOSE_ENV':str(empty),'FIXOPS_IT_PROJECT':project,'FIXOPS_IT_DOCKER':docker}
            result=subprocess.run([gradle,'--no-daemon','-I',str(ROOT/'scripts/resident-lifecycle-it/integration.init.gradle'),'residentLifecycleIntegrationTest'],cwd=member,env=tenv)
            code=result.returncode
        except (OSError, subprocess.SubprocessError, RuntimeError) as exc:
            print('Integration setup/run failed: '+type(exc).__name__,file=sys.stderr)
        finally:
            try: dc('down','-v','--remove-orphans')
            except (OSError, subprocess.SubprocessError):
                print('Cleanup failed; inspect ONLY isolated project '+project,file=sys.stderr); code=1
        print('Report: member-service/build/reports/tests/residentLifecycleIntegrationTest/index.html')
        return code

if __name__=='__main__': raise SystemExit(main())
