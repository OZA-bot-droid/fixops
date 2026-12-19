import json,tempfile,unittest
from pathlib import Path
import release
class Test(unittest.TestCase):
    def test_targets(self):
        self.assertEqual(len(release.targets("publish-only")),13)
        self.assertEqual(len(release.targets("stateless")),9)
        self.assertEqual(set(release.targets("pilot")),{"frontend","gateway"})
        self.assertFalse(set(release.STATE)&set(release.STATELESS))
    def test_paths(self):
        release.paths_allowed(["frontend/src/Main.jsx","scripts/aws09/release.py"],"pilot")
        for p in ["member-service/src/X.java","compose.yml","infra/postgres/bootstrap/01.sql"]:
            with self.assertRaises(ValueError):release.paths_allowed([p],"pilot")
        release.paths_allowed(["ai-service/app/main.py","member-service/src/X.java"],"stateless")
        for p in ["ai-service/alembic/versions/a.py","member-service/src/main/resources/db/migration/V1.sql","member-service/src/main/resources/application.yml"]:
            with self.assertRaises(ValueError):release.paths_allowed([p],"stateless")
    def test_artifacts(self):
        with tempfile.TemporaryDirectory() as d:
            for n in release.PILOT:
                Path(d,n+".json").write_text(json.dumps(dict(service=n,commit=release.BASE,digest="sha256:"+"a"*64)))
            self.assertEqual(len(release.load_images(d,"pilot",release.BASE,"test")),2)
            Path(d,"frontend.json").unlink()
            with self.assertRaises(ValueError):release.load_images(d,"pilot",release.BASE,"test")
    def test_ready(self):
        d={"metadata":{"generation":2},"spec":{"replicas":2},"status":{"observedGeneration":2,"updatedReplicas":2,"replicas":2,"readyReplicas":2,"availableReplicas":2}}
        self.assertTrue(release.ready(d))
        d["status"]["availableReplicas"]=1
        self.assertFalse(release.ready(d))
    def test_strategy(self):
        d={"metadata":{"generation":1},"spec":{"replicas":2,"strategy":{"type":"RollingUpdate","rollingUpdate":{"maxUnavailable":0,"maxSurge":1}},"minReadySeconds":5,"template":{"spec":{"containers":[{"name":"frontend","readinessProbe":{"tcpSocket":{"port":8080}}}]}}},"status":{"observedGeneration":1,"updatedReplicas":2,"replicas":2,"readyReplicas":2,"availableReplicas":2}}
        release.check_strategy(d,"frontend")
        d["spec"]["strategy"]["rollingUpdate"]["maxUnavailable"]=1
        with self.assertRaises(ValueError):release.check_strategy(d,"frontend")
    def test_security_workflow_path(self):
        for mode in ("pilot", "stateless"):
            release.paths_allowed(
                [".github/workflows/fixops-security.yml"],
                mode,
            )
            with self.assertRaises(ValueError):
                release.paths_allowed(
                    [".github/workflows/unreviewed.yml"],
                    mode,
                )
if __name__=="__main__":unittest.main()
