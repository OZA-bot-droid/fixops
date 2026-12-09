-- Existing events have unknown historical role; do not infer from current memberships.
alter table work_order_history add column actor_role varchar(20) check(actor_role in ('ADMIN','TECHNICIAN','USER'));
alter table work_order_assignment_history add column actor_role varchar(20) check(actor_role in ('ADMIN','TECHNICIAN','USER'));
