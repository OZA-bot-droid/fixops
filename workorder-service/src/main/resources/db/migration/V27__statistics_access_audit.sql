-- Append-only application audit of statistics access. Scope fields are requested
-- identifiers, not proof of authorization. Unknown actor stays NULL.
create table work_order_statistics_audit (
 id bigint generated always as identity primary key,
 actor_id bigint,
 membership_id bigint,
 organization_id bigint,
 complex_id bigint,
 requested_days integer not null,
 outcome varchar(10) not null check (outcome in ('SUCCESS','FAILED')),
 failure_type varchar(80),
 occurred_at timestamptz not null default now(),
 check ((outcome='SUCCESS' and actor_id>0 and membership_id>0 and organization_id>0 and requested_days in (7,30,90) and failure_type is null)
     or (outcome='FAILED' and failure_type is not null)),
 check (outcome<>'SUCCESS' or (actor_id is not null and membership_id is not null and organization_id is not null))
);
create index idx_statistics_audit_scope_time on work_order_statistics_audit(organization_id,complex_id,occurred_at desc);
