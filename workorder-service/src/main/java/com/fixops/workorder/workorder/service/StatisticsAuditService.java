package com.fixops.workorder.workorder.service;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Propagation;

@Service
public class StatisticsAuditService {
 private final JdbcTemplate db;
 public StatisticsAuditService(JdbcTemplate db){this.db=db;}
 @Transactional(propagation=Propagation.REQUIRES_NEW)
 public void record(Long actor,Long membership,Long org,Long complex,int days,boolean success,String failure){
  String type=success?null:failure==null||!failure.matches("[A-Za-z0-9_$]{1,80}")?"UnknownFailure":failure;
  int count=db.update("insert into work_order_statistics_audit(actor_id,membership_id,organization_id,complex_id,requested_days,outcome,failure_type) values (?,?,?,?,?,?,?)",actor,membership,org,complex,days,success?"SUCCESS":"FAILED",type);
  if(count!=1)throw new IllegalStateException("Statistics audit write failed");
 }
}
