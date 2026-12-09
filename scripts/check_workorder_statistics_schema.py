#!/usr/bin/env python3
"""Disposable PostgreSQL 16 test of V26/V27/V28 and the actual Java aggregation SQL."""
import pathlib
import subprocess
import time
import uuid
ROOT = pathlib.Path(__file__).resolve().parents[1]
MIG = ROOT / "workorder-service/src/main/resources/db/migration"
NAME = "fixops-workorder-ci-" + uuid.uuid4().hex[:12]
def run(*args, **kwargs):
    return subprocess.run(args, check=True, text=True, **kwargs)
def sql(statement):
    try:
        return run("docker","exec","-i","-e","PGPASSWORD=fixture",NAME,"psql","-h","127.0.0.1","-U","postgres","-d","postgres","-v","ON_ERROR_STOP=1","-XqAt",input=statement,capture_output=True).stdout.strip()
    except subprocess.CalledProcessError as exc:
        print("PostgreSQL regression SQL failed:", exc.stderr, flush=True)
        raise
try:
    run("docker","run","--rm","-d","--name",NAME,"-e","POSTGRES_PASSWORD=fixture","postgres:16-alpine")
    for _ in range(60):
        if subprocess.run(["docker","exec","-e","PGPASSWORD=fixture",NAME,"psql","-h","127.0.0.1","-U","postgres","-d","postgres","-XqAt","-c","select 1"],stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL).returncode == 0:
            break
        time.sleep(1)
    else:
        raise RuntimeError("PostgreSQL not ready")
    # Actual preceding schema files required by the two migrations; no production DB.
    for prefix in ("V2__","V3__","V6__"):
        sql(next(MIG.glob(prefix+"*.sql")).read_text())
    sql("alter table work_order alter column complex_id drop not null;")
    sql("""insert into work_order(id,organization_id,title,complex_id,location_id,reported_by) values
       (1,10,'fixture',20,1,5),(2,10,'other complex',21,1,5),(3,11,'other org',20,1,5),(4,10,'factory fixture',null,1,5);
       insert into work_order_history(work_order_id,from_status,to_status,changed_by) values(1,null,'REPORTED',99);
       insert into work_order_assignment_history(work_order_id,to_technician_id,changed_by) values(1,6,99);""")
    for prefix in ("V26__","V27__","V28__"):
        sql(next(MIG.glob(prefix+"*.sql")).read_text())
    sql("""insert into work_order_history(work_order_id,from_status,to_status,changed_by,actor_role) values
       (1,null,'REPORTED',5,'ADMIN'),(1,'REPORTED','ASSIGNED',5,'ADMIN'),
       (1,'ASSIGNED','IN_PROGRESS',6,'TECHNICIAN'),(2,null,'REPORTED',8,'ADMIN'),
       (3,null,'REPORTED',9,'ADMIN'),(4,null,'REPORTED',7,'ADMIN');
       insert into work_order_assignment_history(work_order_id,to_technician_id,changed_by,actor_role) values
       (1,6,5,'ADMIN'),(2,6,8,'ADMIN');
       insert into work_order_statistics_audit(actor_id,membership_id,organization_id,complex_id,requested_days,outcome) values(5,6,10,20,30,'SUCCESS');
       insert into work_order_statistics_audit(organization_id,complex_id,requested_days,outcome,failure_type) values(10,20,30,'FAILED','BusinessException');""")
    source=(ROOT/"workorder-service/src/main/java/com/fixops/workorder/workorder/service/AdminStatisticsService.java").read_text()
    aggregate=source.split('AGGREGATE_SQL="""',1)[1].split('"""',1)[0]
    def query(complex_id):
        result=aggregate
        for value in ["10",complex_id]+["now()-interval '30 days'","now()+interval '1 second'"]*3:
            result=result.replace("?",value,1)
        assert "?" not in result
        return sql(result)
    assert query("20")=="5|1|1|1"
    assert query("NULL")=="7|1|0|0"
    assert sql("select count(*) from work_order_history where actor_role is null")=="1"
    assert sql("select count(*) from work_order_statistics_audit")=="2"
    sql("insert into work_order_statistics_audit(organization_id,complex_id,requested_days,outcome,failure_type) values(11,20,30,'FAILED','BusinessException'),(10,21,30,'FAILED','BusinessException'),(10,null,30,'FAILED','BusinessException');")
    audit_query=source.split("public AuditPage readAudit",1)[1].split('db.query("""',1)[1].split('"""',1)[0]
    def audit_ids(complex_id,before):
        q=audit_query
        for value in ["10",complex_id,before,before,"2"]:
            q=q.replace("?",value,1)
        assert "?" not in q
        return [row.split("|")[0] for row in sql(q).splitlines()]
    assert audit_ids("20","NULL")==["2","1"]
    assert audit_ids("20","2")==["1"]
    assert audit_ids("NULL","NULL")==["5"]
    sql("""do $$ begin
      begin
        insert into work_order_history(work_order_id,to_status,changed_by,actor_role) values(1,'REPORTED',5,'OWNER');
        raise exception 'invalid role accepted';
      exception when check_violation then null; end;
      begin
        insert into work_order_statistics_audit(requested_days,outcome) values(30,'SUCCESS');
        raise exception 'unauthenticated successful audit accepted';
      exception when check_violation then null; end;
    end $$;""")
    # Verify native SQL cannot create roleless rows or erase an existing role.
    # Legacy NULL rows must remain readable; unrelated updates on them remain possible.
    sql("""do $$ begin
      begin
        insert into work_order_history(work_order_id,to_status,changed_by) values(1,'REPORTED',5);
        raise exception 'missing history role accepted';
      exception when check_violation then null; end;
      begin
        insert into work_order_assignment_history(work_order_id,to_technician_id,changed_by,actor_role) values(1,6,5,null);
        raise exception 'missing assignment role accepted';
      exception when check_violation then null; end;
      begin
        update work_order_history set actor_role=null where changed_by=5;
        raise exception 'history role removal accepted';
      exception when check_violation then null; end;
      begin
        update work_order_assignment_history set actor_role=null where changed_by=5;
        raise exception 'assignment role removal accepted';
      exception when check_violation then null; end;
      begin
        update work_order_history set actor_role='TECHNICIAN' where changed_by=5 and actor_role='ADMIN';
        raise exception 'history role rewrite accepted';
      exception when check_violation then null; end;
      begin
        update work_order_assignment_history set actor_role='TECHNICIAN' where changed_by=5 and actor_role='ADMIN';
        raise exception 'assignment role rewrite accepted';
      exception when check_violation then null; end;
      begin
        update work_order_history set actor_role='ADMIN' where changed_by=99;
        raise exception 'legacy history role fabrication accepted';
      exception when check_violation then null; end;
      begin
        update work_order_assignment_history set actor_role='ADMIN' where changed_by=99;
        raise exception 'legacy assignment role fabrication accepted';
      exception when check_violation then null; end;
      begin
        insert into work_order_assignment_history(work_order_id,to_technician_id,changed_by,actor_role) values(1,6,5,'OWNER');
        raise exception 'invalid assignment role accepted';
      exception when check_violation then null; end;
      update work_order_history set actor_role=actor_role where changed_by=99;
      update work_order_assignment_history set actor_role=actor_role where changed_by=99;
    end $$;""")
    assert sql("select count(*) from work_order_history where changed_by=99 and actor_role is null")=="1"
    assert sql("select count(*) from work_order_assignment_history where changed_by=99 and actor_role is null")=="1"
    assert query("20")=="5|1|1|1"
    print("V26/V27/V28 isolated schema, legacy roles, immutable actor roles, exact scope aggregation and audit constraints passed")
finally:
    subprocess.run(["docker","rm","-f",NAME],stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL)
