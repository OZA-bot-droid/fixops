"""AWS-09, image-only update; no changes to Secrets, Jobs, StatefulSets or Ingress."""
import argparse, json, os, pathlib, re, subprocess, time

PILOT=("gateway","frontend")
STATELESS=("member","asset","workorder","inventory","mcp","ai","gateway","operations-console","frontend")
STATE=("postgres","redis","rabbitmq","monitoring")
ALL=STATELESS+STATE
BASE="aab17290651e0e4510c81f5714a37e3c5bbeb429"
ANN="fixops.io/source-sha"
SHA=re.compile(r"^[0-9a-f]{40}$")
DIGEST=re.compile(r"^sha256:[0-9a-f]{64}$")
def targets(mode):
    return {"pilot":PILOT,"stateless":STATELESS,"publish-only":ALL}[mode]
def run(*args):
    return subprocess.check_output(args,text=True).strip()
def k(*args):
    return run("kubectl","-n","fixops",*args)
def get(name):
    return json.loads(k("get","deployment",name,"-o","json"))
def container(d,name):
    matches=[c for c in d["spec"]["template"]["spec"]["containers"] if c["name"]==name]
    if len(matches)!=1: raise ValueError("Unexpected container: "+name)
    return matches[0]
def ready(d):
    s=d["spec"]; t=d.get("status",{}); n=s.get("replicas",1)
    return (n>0 and t.get("observedGeneration",0)>=d["metadata"]["generation"]
            and t.get("updatedReplicas",0)==n and t.get("replicas",0)==n
            and t.get("readyReplicas",0)==n and t.get("availableReplicas",0)==n)
def wait(name, image, timeout=1100):
    until=time.monotonic()+timeout
    while time.monotonic()<until:
        d=get(name)
        if container(d,name)["image"]!=image: raise ValueError("Concurrent image update: "+name)
        if ready(d): return
        if any(c.get("type")=="Progressing" and c.get("reason")=="ProgressDeadlineExceeded" for c in d.get("status",{}).get("conditions",[])):
            raise RuntimeError("ProgressDeadlineExceeded: "+name)
        time.sleep(10)
    raise TimeoutError(name)
def frontend_gates():
    pods=json.loads(k("get","pods","-l","app.kubernetes.io/name=frontend","-o","json"))["items"]
    pods=[p for p in pods if "deletionTimestamp" not in p["metadata"]]
    if not pods: raise ValueError("No frontend pods")
    for p in pods:
        gates=[g["conditionType"] for g in p["spec"].get("readinessGates",[]) if g["conditionType"].startswith("target-health.elbv2.k8s.aws/")]
        cond={c["type"]:c["status"] for c in p.get("status",{}).get("conditions",[])}
        if not gates or any(cond.get(g)!="True" for g in gates) or cond.get("Ready")!="True":
            raise ValueError("Frontend ALB readiness gate missing/unready: "+p["metadata"]["name"])
def check_strategy(d,name):
    s=d["spec"]; ru=s.get("strategy",{}).get("rollingUpdate",{})
    if s.get("strategy",{}).get("type")!="RollingUpdate" or ru.get("maxUnavailable")!=0 or ru.get("maxSurge")!=1:
        raise ValueError("Unexpected RollingUpdate strategy: "+name)
    if not container(d,name).get("readinessProbe") or s.get("minReadySeconds",0)<5:
        raise ValueError("Missing readiness/minReadySeconds: "+name)
    if name in PILOT and s.get("replicas",1)<2: raise ValueError("Pilot needs 2 replicas: "+name)
    if not ready(d): raise ValueError("Not stable before deployment: "+name)
def paths_allowed(paths,mode):
    safe=("docs/",".github/workflows/fixops-aws09.yml","scripts/aws09/")
    roots=("frontend/","gateway/") if mode=="pilot" else ("frontend/","gateway/","member-service/","asset-service/","workorder-service/","inventory-service/","ai-service/","mcp-server/","operations-console/")
    for p in paths:
        low=p.lower()
        if any(x in low for x in ("migration","alembic","/db/","bootstrap","schema.sql","application.yml","application.yaml","application.properties")):
            raise ValueError("DB/config change requires maintenance review: "+p)
        if p in ("README.md", ".github/workflows/fixops-security.yml") or p.startswith(safe):
            continue
        if not p.startswith(roots): raise ValueError("Outside allowed deployment scope: "+p)
def check_diff(old,new,mode):
    if not SHA.fullmatch(old or ""): raise ValueError("Missing deployment source SHA; run admin baseline first")
    run("git","merge-base","--is-ancestor",old,new)
    paths=run("git","diff","--name-only","--no-renames",old,new).splitlines()
    paths_allowed(paths,mode)
def patch(name,d,image,sha):
    payload={"metadata":{"resourceVersion":d["metadata"]["resourceVersion"],"annotations":{ANN:sha}},"spec":{"template":{"spec":{"containers":[{"name":name,"image":image}]}}}}
    k("patch","deployment",name,"--type=strategic","-p",json.dumps(payload))
def load_images(folder,mode,sha,registry):
    imgs={}
    for path in pathlib.Path(folder).glob("*.json"):
        d=json.loads(path.read_text()); name=d["service"]
        if name in imgs or name not in targets(mode) or d["commit"]!=sha or not DIGEST.fullmatch(d["digest"]):
            raise ValueError("Invalid image artifact: "+str(path))
        imgs[name]=f"{registry}/fixops/{name}@{d['digest']}"
    if set(imgs)!=set(targets(mode)): raise ValueError("Incomplete image artifact set")
    return imgs
def deploy(mode,folder,sha,registry):
    if mode not in ("pilot","stateless"): raise ValueError("Invalid deployment mode")
    if not SHA.fullmatch(sha): raise ValueError("Invalid release SHA")
    if run("git","rev-parse","HEAD")!=sha: raise ValueError("Checkout mismatch")
    if run("git","ls-remote","origin","refs/heads/develop").split()[0]!=sha:
        raise ValueError("Not current develop head; dispatch a new run")
    imgs=load_images(folder,mode,sha,registry)
    before={}
    frontend_gates()
    for n in targets(mode):
        d=get(n); check_strategy(d,n)
        old=container(d,n)["image"]; oldsha=d["metadata"].get("annotations",{}).get(ANN,"")
        if not re.fullmatch(re.escape(registry)+r"/fixops/"+re.escape(n)+r"@sha256:[0-9a-f]{64}",old):
            raise ValueError("Existing image not pinned to expected ECR: "+n)
        check_diff(oldsha,sha,mode)
        before[n]=(old,oldsha)
        run("aws","ecr","describe-images","--repository-name","fixops/"+n,"--image-ids","imageDigest="+imgs[n].split("@")[1],"--region","ap-northeast-2")
    changed=[]
    try:
        for n in targets(mode):
            old,oldsha=before[n]; d=get(n)
            if container(d,n)["image"]!=old or d["metadata"].get("annotations",{}).get(ANN)!=oldsha:
                raise ValueError("Concurrent deployment: "+n)
            if not ready(d): raise ValueError("Not stable: "+n)
            if old==imgs[n] and oldsha==sha: continue
            changed.append(n)
            patch(n,d,imgs[n],sha)
            wait(n,imgs[n])
            if n=="frontend": frontend_gates()
            print("Rolled out",n,flush=True)
    except Exception:
        errors=[]
        for n in reversed(changed):
            try:
                d=get(n)
                if container(d,n)["image"]==before[n][0] and d["metadata"].get("annotations",{}).get(ANN)==before[n][1]: continue
                if container(d,n)["image"]!=imgs[n] or d["metadata"].get("annotations",{}).get(ANN)!=sha: raise ValueError("Concurrent update")
                patch(n,d,*before[n]);wait(n,before[n][0])
                print("Restored",n,flush=True)
            except Exception as e: errors.append(f"{n}: {e}")
        if errors: print("MANUAL RECOVERY REQUIRED: "+"; ".join(errors),flush=True)
        raise
def main():
    p=argparse.ArgumentParser(); p.add_argument("mode",choices=["pilot","stateless","publish-only"]);p.add_argument("--plan",action="store_true");p.add_argument("--artifacts");p.add_argument("--sha");p.add_argument("--registry");a=p.parse_args()
    if a.plan: print(json.dumps(list(targets(a.mode))))
    else: deploy(a.mode,a.artifacts,a.sha,a.registry)
if __name__=="__main__":main()
