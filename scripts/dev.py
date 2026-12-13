#!/usr/bin/env python3
"""FixOps local environment bootstrap/runner. Python >=3.12 standard library only.
Usage: python scripts/dev.py init|doctor|db-up|db-down|db-check|env <service>|run <service>|frontend|python <ai|mcp> [--integration]
"""
from __future__ import annotations
import argparse, os, pathlib, re, secrets, shutil, subprocess, sys
from inventory_credentials import RECIPIENTS, SCOPED_RECIPIENTS, MANAGED, validate, scoped_environment, compose_mapping_errors
ROOT=pathlib.Path(__file__).resolve().parents[1]
DBS={'member':'member_db','asset':'asset_db','workorder':'workorder_db','inventory':'inventory_db','ai':'ai_db'}
ROLES={n:f'{n}_app' for n in DBS}
SERVICES={'gateway':'gateway','member':'member-service','asset':'asset-service','workorder':'workorder-service','inventory':'inventory-service'}
CRED=ROOT/'.env'
KEYS=ROOT/'local-secrets'/'jwt'


def die(message):raise SystemExit('ERROR: '+message)
def load_env(path):
    if not path.is_file():die('설정 파일이 없습니다: '+str(path)+' (먼저 init)')
    out={}
    for line in path.read_text(encoding='utf-8').splitlines():
        s=line.strip()
        if not s or s.startswith('#'):continue
        k,sep,v=s.partition('=')
        if not sep:die('잘못된 .env 항목: '+k)
        out[k.strip()]=v.strip().strip('"').strip("'")
    return out

def init():
    if CRED.exists():
        print('.env 유지: 기존 DB 비밀번호를 변경하지 않습니다')
    else:
        data={
            'POSTGRES_PASSWORD':secrets.token_hex(24),
            'REDIS_PASSWORD':secrets.token_hex(24),
            'RABBITMQ_PASSWORD':secrets.token_hex(24),
            }
        for n in DBS:data[n.upper()+'_DB_PASSWORD']=secrets.token_hex(24)
        for key in SCOPED_RECIPIENTS:data[key]=secrets.token_urlsafe(32)
        template=(ROOT/'.env.example').read_text(encoding='utf-8')
        for k,v in data.items(): template=re.sub(rf'(?m)^{k}=.*$',f'{k}={v}',template)
        CRED.write_text(template,encoding='utf-8')
        try:CRED.chmod(0o600)
        except OSError:pass
        print('개발자 전용 .env 생성')
    KEYS.mkdir(parents=True,exist_ok=True)
    priv,pub=KEYS/'private_key.pem',KEYS/'public_key.pem'
    if priv.exists() and pub.exists():print('JWT 키 유지')
    elif priv.exists()!=pub.exists():die('JWT 개인키/공개키 일부만 존재합니다. 수동 점검 필요')
    else:
        if not shutil.which('java'): die('Java 21 required to generate JWT keys')
        subprocess.run(['java',str(ROOT/'scripts/GenerateJwtKeys.java'),str(KEYS)],check=True,cwd=ROOT)


def env_for(service,integrate=False):
    src=CRED
    if integrate and not src.exists():die('팀장 공유 DB에 맞는 별도 .env를 준비하세요')
    vals=load_env(src)
    host=os.environ.get('INTEGRATION_DB_HOST', '192.168.0.84') if integrate else '127.0.0.1'
    required={key for key, recipients in RECIPIENTS.items() if service in recipients}
    if required:
        errors=validate(vals,required)
        if errors:die('; '.join(errors))
    env=scoped_environment(os.environ,service,vals)
    env['SPRING_PROFILES_ACTIVE']='local'
    env['APP_ENV']='integration' if integrate else 'local'
    env['JWT_PRIVATE_KEY_PATH']=str(KEYS/'private_key.pem')
    env['JWT_PUBLIC_KEY_PATH']=str(KEYS/'public_key.pem')
    # Redis configuration for local Java services
    if service in ('member', 'gateway'):
        redis_password = vals.get('REDIS_PASSWORD', '')
        if (not redis_password or redis_password.startswith('REPLACE_')):
            die('REDIS_PASSWORD를 .env에 설정하세요')
        redis_host = (os.environ.get('INTEGRATION_REDIS_HOST',host)
            if integrate else vals.get('REDIS_HOST','127.0.0.1'))
        env.update(REDIS_HOST=redis_host, REDIS_PORT=vals.get('REDIS_PORT','6379'),
            REDIS_PASSWORD=redis_password,
        )
    if service in ('member','workorder'):
        env['FIXOPS_MESSAGING_ENABLED']=vals.get('FIXOPS_MESSAGING_ENABLED','false')
        env['FIXOPS_NOTIFICATION_CONSUMER_ENABLED']=vals.get('FIXOPS_NOTIFICATION_CONSUMER_ENABLED','false')
        env['RABBITMQ_HOST']=vals.get('RABBITMQ_HOST','127.0.0.1')
        env['RABBITMQ_PORT']=vals.get('RABBITMQ_PORT','5672')
        env['RABBITMQ_USER']=vals.get('RABBITMQ_USER','fixops_local')
        env['RABBITMQ_PASSWORD']=vals.get('RABBITMQ_PASSWORD','')
        if env['FIXOPS_MESSAGING_ENABLED'].lower()=='true':
            if len(env['RABBITMQ_PASSWORD'])<32 or env['RABBITMQ_USER']=='guest':
                die('RabbitMQ 전용 계정 및 32자 이상 비밀번호를 설정하세요')
        if vals.get('WORKORDER_NOTIFICATION_RELAY_ENABLED','false').lower()=='true':
            die('기존 HTTP Relay는 제거되었습니다. 환경변수를 삭제하세요')
    env.pop('FIXOPS_DELEGATED_ADMIN_ENABLED', None)
    if service == 'member':
        delegated = vals.get('FIXOPS_DELEGATED_ADMIN_ENABLED', 'false').strip().lower()
        if delegated not in ('true', 'false'):
            die('FIXOPS_DELEGATED_ADMIN_ENABLED는 true 또는 false로 설정하세요')
        env['FIXOPS_DELEGATED_ADMIN_ENABLED'] = delegated
        env['AUTH_COOKIE_SECURE'] = vals.get(
            'AUTH_COOKIE_SECURE',
            'false'
        )
        env['AUTH_ALLOWED_ORIGINS'] = vals.get(
            'AUTH_ALLOWED_ORIGINS',
            'http://localhost:5173,http://localhost:8088'
        )
    if service in DBS:
        name=DBS[service]
        env.update(DB_URL=f'jdbc:postgresql://{host}:5432/{name}',DB_USER=ROLES[service],DB_PASSWORD=vals[service.upper()+'_DB_PASSWORD'])
        env['DATABASE_URL']=f'postgresql://{ROLES[service]}:{vals[service.upper()+"_DB_PASSWORD"]}@{host}:5432/{name}'
    for name in ('member','asset','workorder','inventory','ai'):
        env[name.upper()+'_SERVICE_URL']=f'http://127.0.0.1:{dict(member=8081,asset=8082,workorder=8083,inventory=8084,ai=8085)[name]}'
    for key in ('WORKORDER_GRPC_TARGET','WORKORDER_GRPC_ENABLED','WORKORDER_GRPC_HOST','WORKORDER_GRPC_PORT','WORKORDER_GRPC_COMMAND_ENABLED',):
        env.pop(key,None)
    if service == 'mcp':
        env['WORKORDER_GRPC_TARGET'] = vals.get('WORKORDER_GRPC_TARGET', '127.0.0.1:9093')
        env['WORKORDER_GRPC_ENABLED'] = vals.get('WORKORDER_GRPC_ENABLED', 'false')
        if env['WORKORDER_GRPC_ENABLED'].lower() == 'true':
            errors = validate(vals, {'WORKORDER_GRPC_SERVICE_KEY'})
            if errors: die('; '.join(errors))
    env['MCP_SERVER_URL']='http://127.0.0.1:8090/mcp'
    member_keys=(
        'PLATFORM_ADMIN_EMAIL',
        'PLATFORM_ADMIN_PASSWORD',
        'ROSTER_ENCRYPTION_KEY',
        'ROSTER_LOOKUP_KEY',
        'VERIFICATION_PROVIDER',
        'VERIFICATION_EMAIL_PROVIDER',
        'VERIFICATION_SMS_PROVIDER',
        'MAIL_HOST',
        'MAIL_PORT',
        'MAIL_USERNAME',
        'MAIL_PASSWORD',
        'MAIL_FROM',
        'FIXOPS_PUBLIC_URL',
        'VERIFICATION_HASH_KEY',
        'VERIFICATION_ENDPOINT',
        'VERIFICATION_SECRET',
        'VERIFICATION_DEMO_EMAILS',
        'VERIFICATION_DEMO_PHONES',
        'KAPT_SERVICE_KEY',
        'MEMBER_UNIT_INTERNAL_KEY',
        'ASSET_AUTHZ_KEY',
        'WORKORDER_AUTHZ_KEY',
        'INVENTORY_AUTHZ_KEY',
        'AI_AUTHZ_KEY'
        )
    if service == 'member':
        for k in member_keys: env[k]=vals.get(k,'')
        env['VERIFICATION_PROVIDER']=vals.get('VERIFICATION_PROVIDER','disabled')
        env['SPRING_PROFILES_ACTIVE']=vals.get('MEMBER_SPRING_PROFILES_ACTIVE','local')
    elif service in ('asset','workorder','inventory','ai'):
        k=service.upper()+'_AUTHZ_KEY'
        env[k]=vals.get(k,'')
        if service=='asset':env['MEMBER_UNIT_INTERNAL_KEY']=vals.get('MEMBER_UNIT_INTERNAL_KEY','')
    if service == 'member':
        env['KAPT_CATALOG_SYNC_ENABLED'] = vals.get(
            'KAPT_CATALOG_SYNC_ENABLED', 'false')
    if service == 'asset':
        env['BUILDING_REGISTER_SERVICE_KEY'] = (
            vals.get('BUILDING_REGISTER_SERVICE_KEY')
            or vals.get('KAPT_SERVICE_KEY', ''))
    if service in ('workorder','inventory'):
        env['INVENTORY_WORKORDER_SERVICE_KEY'] = vals.get('INVENTORY_WORKORDER_SERVICE_KEY','')
    # WorkOrder 환경변수 주입
    if service == 'workorder':

        # 공휴일 API 인증키
        env['KAPT_SERVICE_KEY'] = vals.get(
            'KAPT_SERVICE_KEY',
            ''
        )

        # gRPC Server 활성화 여부
        env['WORKORDER_GRPC_ENABLED'] = vals.get(
            'WORKORDER_GRPC_ENABLED',
            'false'
        )

        # gRPC Server 실행 주소
        env['WORKORDER_GRPC_HOST'] = vals.get(
            'WORKORDER_GRPC_HOST',
            '127.0.0.1'
        )

        # gRPC Server 포트
        env['WORKORDER_GRPC_PORT'] = vals.get(
            'WORKORDER_GRPC_PORT',
            '9093'
        )

        # gRPC 서비스 인증키
        env['WORKORDER_GRPC_SERVICE_KEY'] = vals.get(
            'WORKORDER_GRPC_SERVICE_KEY',
            ''
        )

        # 방문 예약 변경 RPC 활성화 여부
        env['WORKORDER_GRPC_COMMAND_ENABLED'] = vals.get(
            'WORKORDER_GRPC_COMMAND_ENABLED',
            'false'
        )
    for name in ('MCP_TOOLS_ENABLED', 'BOOKING_TOOLS_ENABLED'):
        env.pop(name, None)
    if service in ('ai', 'mcp'):
        errors = validate(vals, set())
        if errors: die('; '.join(errors))
    if service == 'ai':
        env.update(
            MCP_TOOLS_ENABLED=vals.get('MCP_TOOLS_ENABLED', 'false'),
            BOOKING_TOOLS_ENABLED=vals.get('BOOKING_TOOLS_ENABLED', 'false'),
            DB_HOST=host,
            DB_PORT=vals.get('DB_PORT', '5432'),
            DB_NAME=DBS['ai'],
            DB_USER=ROLES['ai'],
            DB_PASSWORD=vals['AI_DB_PASSWORD'],
            OPENAI_API_KEY=vals.get('OPENAI_API_KEY', ''),
            OPENAI_MODEL=vals.get('OPENAI_MODEL', ''),
            EMBEDDING_MODEL=vals.get(
                'EMBEDDING_MODEL',
                'text-embedding-3-small'
            ),
            EMBEDDING_DIMENSIONS=vals.get(
                'EMBEDDING_DIMENSIONS',
                '1536'
            ),
        )
    if service == 'mcp':
        env['BOOKING_TOOLS_ENABLED']=vals.get('BOOKING_TOOLS_ENABLED','false')
#         env.update(
#             MCP_PORT='8090',
#             MCP_BIND_HOST='127.0.0.1',
#         )
        env.update(
            MCP_PORT='8090',
            MCP_BIND_HOST='127.0.0.1',

            # WorkOrder gRPC Client 인증키
            WORKORDER_GRPC_SERVICE_KEY=vals.get(
                'WORKORDER_GRPC_SERVICE_KEY',
                ''
            ),
        )
    return env

def run(command,env=None,cwd=None):
    print('실행:', ' '.join(map(str,command)))
    raise SystemExit(subprocess.run(command,cwd=cwd,env=env).returncode)

def doctor():
    required=['java','node','npm','docker','uv']
    failed=[]
    for name in required:
        if shutil.which(name):print('OK',name,shutil.which(name))
        else:print('MISSING',name);failed.append(name)
    for path in [CRED,KEYS/'private_key.pem',KEYS/'public_key.pem']:
        print('OK' if path.is_file() else 'MISSING',path.relative_to(ROOT))
        if not path.is_file():failed.append(str(path))
    for name in SERVICES.values():
        directory=ROOT/name
        wrapper='gradlew.bat' if os.name=='nt' else 'gradlew'
        good=(directory/wrapper).is_file() and (directory/'gradle/wrapper/gradle-wrapper.jar').is_file()
        print('OK' if good else 'PENDING',name,'Gradle Wrapper (or install Gradle 8.14.3)')
        if not good and not shutil.which('gradle'):failed.append(name+' gradle')
    for name in ['frontend/package-lock.json','ai-service/uv.lock','mcp-server/uv.lock']:
        print('OK' if (ROOT/name).is_file() else 'PENDING',name)
    if failed:print('필수 준비 누락:',', '.join(failed));return 1
    return 0

def check_credentials():
    vals=load_env(CRED)
    errors=validate(vals)+compose_mapping_errors((ROOT/'compose.yml').read_text(encoding='utf-8'))
    if errors:die('; '.join(errors))
    print('OK: Inventory REST credentials and Compose recipient contract')


def db_action(action,integrate=False):
    if integrate:die('안전 조치: 통합 DB 기동은 팀장 PC에서 명시적 Compose 명령으로만 수행합니다')
    source=load_env(CRED)
    if any(v.startswith('REPLACE_') for v in source.values()):die('비밀번호를 교체하세요')
    command=['docker','compose','--env-file',str(CRED),'-f',str(ROOT/'compose.yml')]
    if action=='up':
        check_credentials()
        command+=['up','-d']
    elif action=='down':command+=['down']
    else:command+=['ps']
    run(command,env={k:v for k,v in os.environ.items() if k.upper() not in MANAGED},cwd=ROOT)

def check_db():
    env=load_env(CRED)
    c=['docker','compose','--env-file',str(CRED),'-f',str(ROOT/'compose.yml'),'exec','-T','postgres','psql','-U','postgres','-d','postgres','-Atc',"SELECT datname FROM pg_database WHERE datname IN ('member_db','asset_db','workorder_db','inventory_db','ai_db') ORDER BY 1"]
    p=subprocess.run(c,cwd=ROOT,capture_output=True,text=True)
    if p.returncode:die(p.stderr.strip())
    got=set(p.stdout.splitlines())
    if got!=set(DBS.values()):die(f'DB 누락: {set(DBS.values())-got}')
    print('OK: 5개 서비스 DB 확인')
    c=c[:];c[-3]='ai_db';c[-1]="SELECT extversion FROM pg_extension WHERE extname='vector'"
    p=subprocess.run(c,cwd=ROOT,capture_output=True,text=True)
    if p.returncode or p.stdout.strip()!='0.8.2':die('ai_db vector 0.8.2 검증 실패: '+p.stdout+' '+p.stderr)
    print('OK: ai_db vector 0.8.2')

def print_env(service,integ):
    env=env_for(service,integ)
    names=['APP_ENV','SPRING_PROFILES_ACTIVE','DB_URL','DB_USER','JWT_PUBLIC_KEY_PATH','WORKORDER_GRPC_TARGET','REDIS_HOST','REDIS_PORT','FIXOPS_DELEGATED_ADMIN_ENABLED',]
    for name in names:
        if name in env:print(name+'='+env[name])
    if service in ('member','gateway'):
        print('REDIS_PASSWORD='+('CONFIGURED' if env.get('REDIS_PASSWORD') else 'MISSING'))
    print('DB_PASSWORD / DATABASE_URL / JWT 개인키 값은 화면에 표시하지 않습니다')

def launch_service(service,integ):
    if service not in SERVICES:die('지원 서비스: '+', '.join(SERVICES))
    env=env_for(service,integ)
    folder=ROOT/SERVICES[service]
    wrapper=folder/('gradlew.bat' if os.name=='nt' else 'gradlew')
    if (folder/'gradle/wrapper/gradle-wrapper.jar').is_file() and wrapper.is_file():
        command=[str(wrapper),'bootRun','--no-daemon']
    elif shutil.which('gradle'):
        print('WARN: Wrapper 없음. 설치된 Gradle 버전이 8.14.3인지 직접 확인하십시오')
        command=['gradle','bootRun','--no-daemon']
    else:die('Gradle Wrapper 또는 Gradle 8.14.3을 먼저 준비하세요')
    run(command,env=env,cwd=folder)

def launch_python(service, integ):
    if service not in ('ai', 'mcp'):
        die('python ai|mcp만 지원')
    folder = ROOT / (
        'ai-service'
        if service == 'ai'
        else 'mcp-server'
    )
    if not (folder / 'uv.lock').is_file():
        die(
            f'{folder.name}/uv.lock 필요. '
            'uv lock 후 커밋하세요'
        )
    env = env_for(service, integ)
    uv_command = [
        'uv', 'run',
        '--locked',
        '--group', 'dev'
    ]
    if service == 'ai':
        # 팀 공용 DB는 관리자가 별도로 마이그레이션
        if not integ:
            subprocess.run(
                uv_command + [
                    'alembic', 'upgrade', 'head'
                ],
                env=env,
                cwd=folder,
                check=True
            )
        run(
            uv_command + [
                'uvicorn',
                'app.main:app',
                '--reload',
                '--host', '127.0.0.1',
                '--port', '8085'
            ],
            env=env,
            cwd=folder
        )
    elif service == 'mcp':
        run(
            uv_command + [
                'python', '-m', 'app.server'
            ],
            env=env,
            cwd=folder
        )

def main():
    p=argparse.ArgumentParser();p.add_argument('action',choices=['init','doctor','db-up','db-down','db-check','credentials-check','env','run','frontend','python']);p.add_argument('service',nargs='?');p.add_argument('--integration',action='store_true');a=p.parse_args()
    if a.action=='init':init()
    elif a.action=='doctor':sys.exit(doctor())
    elif a.action=='db-up':db_action('up',a.integration)
    elif a.action=='db-down':db_action('down',a.integration)
    elif a.action=='db-check':check_db()
    elif a.action=='credentials-check':check_credentials()
    elif a.action=='env':print_env(a.service or 'member',a.integration)
    elif a.action=='run':launch_service(a.service or 'member',a.integration)
    elif a.action=='frontend':
        if not (ROOT/'frontend/package-lock.json').is_file():die('frontend/package-lock.json 필요. npm install --package-lock-only 실행 후 커밋')
        run(['npm','run','dev'],env=scoped_environment(os.environ,'frontend',{}),cwd=ROOT/'frontend')
    elif a.action=='python':launch_python(a.service or 'ai',a.integration)
if __name__=='__main__':main()
