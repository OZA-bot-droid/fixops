"""Run Member migration SQL and behavioral assertions in a disposable PostgreSQL 16 container."""
import argparse
import re
import secrets
import subprocess
import time
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
MIGRATIONS = ROOT / 'member-service/src/main/resources/db/migration'
LEGACY = re.compile(r'\b(?:resident_units|resident_enrollments|resident_registration_codes|resident_registration_attempts|direct_resident_applications)\b', re.I)


def run(*args, data=None):
    return subprocess.run(args, input=data, check=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--static-only', action='store_true')
    args = parser.parse_args()
    files = sorted(MIGRATIONS.glob('V*__*.sql'), key=lambda p: int(p.name.split('__')[0][1:]))
    versions = [int(p.name.split('__')[0][1:]) for p in files]
    if not versions or versions[-1] < 31 or versions != list(range(1, versions[-1] + 1)):
        raise SystemExit(f'Expected contiguous migration versions starting at 1, including 1..31; found {versions}')
    for p in files:
        if LEGACY.search(p.read_text(encoding='utf-8-sig')):
            raise SystemExit(f'Legacy table reference: {p}')
    for p in (ROOT / 'member-service/src/main/java').rglob('*.java'):
        if LEGACY.search(p.read_text(encoding='utf-8-sig')):
            raise SystemExit(f'Legacy table reference: {p}')
    # Inspect executable configuration and production sources, not historical docs/tests.
    retired = re.compile(r'\b(?:FIXOPS_HOUSEHOLD_AUTH_ENABLED|householdAuthEnabled|HOUSEHOLD_ADMISSION_ENABLED|HOUSEHOLD_AUTHORIZATION_ENABLED|setHouseholdEnabled|LEGACY_RESIDENT_ENROLLMENT_DISABLED)\b')
    config = [ROOT / '.env.example', ROOT / 'compose.yml', ROOT / 'scripts/dev.py']
    sources = []
    for service in ('gateway', 'member-service', 'asset-service', 'workorder-service', 'inventory-service'):
        sources.extend((ROOT / service / 'src/main').rglob('*.java'))
        sources.extend((ROOT / service / 'src/main/resources').rglob('*.yml'))
    for service in ('ai-service', 'mcp-server'):
        sources.extend((ROOT / service / 'app').rglob('*.py'))
    for pattern in ('*.js', '*.jsx', '*.mjs', '*.ts', '*.tsx'):
        sources.extend(p for p in (ROOT / 'frontend/src').rglob(pattern) if '.test.' not in p.name and '.spec.' not in p.name)
    for p in config + sources:
        if retired.search(p.read_text(encoding='utf-8-sig')):
            raise SystemExit(f'Retired authentication reference: {p}')
    print('PASS: migration numbering and runtime legacy references', flush=True)
    if args.static_only:
        return
    name = 'fixops-schema-check-' + secrets.token_hex(6)
    password = secrets.token_urlsafe(24)
    started = False
    try:
        run('docker', 'run', '--rm', '-d', '--name', name, '--network', 'none', '-e', 'POSTGRES_PASSWORD='+password, '-e', 'POSTGRES_DB=member_db', 'postgres:16')
        started = True
        for _ in range(90):
            probe = subprocess.run(['docker','exec',name,'pg_isready','-h','127.0.0.1','-U','postgres','-d','member_db'],stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL)
            if probe.returncode == 0:
                break
            time.sleep(1)
        else:
            raise RuntimeError('Disposable PostgreSQL did not become ready')
        def sql(p):
            run('docker','exec','-i',name,'psql','-X','-v','ON_ERROR_STOP=1','-U','postgres','-d','member_db','-1','-f','-', data=p.read_text(encoding='utf-8-sig').encode('utf-8'))
        for p in files:
            print('Applying', p.name, flush=True)
            sql(p)
        sql(ROOT / 'scripts/db/member_fresh_schema_assertions.sql')
        print('PASS: all migration SQL and behavioral assertions', flush=True)
    finally:
        if started:
            subprocess.run(['docker','rm','-f','-v',name],check=False)

if __name__ == '__main__':
    main()
