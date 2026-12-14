"""Download pinned official OTel agent, verify committed SHA256, atomically install."""
import hashlib, os, pathlib, re, tempfile, urllib.request, zipfile
VERSION = '2.34.0'
URL = f'https://github.com/open-telemetry/opentelemetry-java-instrumentation/releases/download/v{VERSION}/opentelemetry-javaagent.jar'
LIMIT = 100 * 1024 * 1024

def digest(path):
    with path.open('rb') as f: return hashlib.file_digest(f, 'sha256').hexdigest()

def install(target, checksum):
    expected = checksum.read_text().strip().lower()
    if not re.fullmatch(r'[0-9a-f]{64}', expected): raise ValueError('Invalid committed SHA-256')
    target.parent.mkdir(parents=True, exist_ok=True)
    if target.is_file() and digest(target) == expected:
        print('Verified cached agent'); return
    temp = None
    try:
        with tempfile.NamedTemporaryFile(dir=target.parent, delete=False) as f:
            temp = pathlib.Path(f.name)
            with urllib.request.urlopen(urllib.request.Request(URL, headers={'User-Agent':'FixOps-Agent-Bootstrap'}), timeout=120) as r:
                total = 0
                while chunk := r.read(1024*1024):
                    total += len(chunk)
                    if total > LIMIT: raise ValueError('Agent exceeds size limit')
                    f.write(chunk)
        if digest(temp) != expected: raise ValueError('Agent SHA-256 mismatch')
        with zipfile.ZipFile(temp) as jar:
            if 'META-INF/MANIFEST.MF' not in jar.namelist(): raise ValueError('Invalid JAR')
        temp.chmod(0o444)
        os.replace(temp, target)
        print('Installed verified OTel agent', VERSION)
    finally:
        if temp is not None: temp.unlink(missing_ok=True)

if __name__ == '__main__':
    install(pathlib.Path('/agent/opentelemetry-javaagent.jar'), pathlib.Path('/bootstrap/opentelemetry-javaagent.jar.sha256'))
