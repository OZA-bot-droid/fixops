package com.fixops.member.service;
import com.fixops.member.notification.NotificationSignals;
import jakarta.validation.constraints.*;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.Instant;
import java.util.UUID;

@Service
public class NotificationIngressService {
    private final JdbcTemplate db;
    private final ApplicationEventPublisher signals;
    public NotificationIngressService(JdbcTemplate db,ApplicationEventPublisher signals){this.db=db;this.signals=signals;}
    public record Event(@NotNull UUID eventId,@Positive Long reportId,@Positive Long workOrderId,
        @NotNull @Positive Long organizationId,@Positive Long complexId,@NotNull @Positive Long locationId,
        @NotNull @Positive Long reporterMemberId,@Positive Long reporterOccupancyVersion,
        @NotNull @Pattern(regexp="WORK_ORDER_REPORTED|WORK_ORDER_ASSIGNED|WORK_ORDER_COMPLETED") String eventType,
        @NotNull Instant occurredAt, Long assignmentHistoryId, Long assignedTechnicianId, Long reporterHomeLocationId){
        public Event(UUID eventId,Long reportId,Long workOrderId,Long organizationId,Long complexId,Long locationId,Long reporterMemberId,Long reporterOccupancyVersion,String eventType,Instant occurredAt,Long assignmentHistoryId,Long assignedTechnicianId){
            this(eventId,reportId,workOrderId,organizationId,complexId,locationId,reporterMemberId,reporterOccupancyVersion,eventType,occurredAt,assignmentHistoryId,assignedTechnicianId,null);
        }
        public Event(UUID eventId,Long reportId,Long workOrderId,Long organizationId,Long complexId,Long locationId,Long reporterMemberId,Long reporterOccupancyVersion,String eventType,Instant occurredAt){
            this(eventId,reportId,workOrderId,organizationId,complexId,locationId,reporterMemberId,reporterOccupancyVersion,eventType,occurredAt,null,null);
        }
    }
    @Transactional
    public String receiveBroker(Event e){
        if(e.reporterOccupancyVersion()!=null){
            if(e.reporterOccupancyVersion()<=0||e.reporterHomeLocationId()==null||e.reporterHomeLocationId()<=0||e.complexId()==null)
                throw new IllegalArgumentException("Invalid household scope");
        }else if(e.reporterHomeLocationId()!=null)throw new IllegalArgumentException("Unexpected home scope");
        if(e.assignmentHistoryId()!=null)return receiveAssignment(e);
        return e.reporterOccupancyVersion()==null ? receivePersonal(e) : receiveHousehold(e);
    }
    private String receivePersonal(Event e){
        int inserted=db.update("""
            INSERT INTO notification_event_receipts(event_id) VALUES (?) ON CONFLICT DO NOTHING
            """,e.eventId());
        if(inserted==0)return "ACCEPTED";
        // Report-linked personal reporter; administrator fan-out is evaluated independently.
        // Personal USER recipients belong to factories only. Building residents use
        // the version-bound household path; never infer an occupancy from a personal event.
        var recipients=db.queryForList("""
            select om.id,om.role,om.member_id from organization_members om
            join organizations o on o.id=om.organization_id and o.status='ACTIVE'
            join members m on m.id=om.member_id and m.account_type='PERSONAL' and m.email_verified=true
            where om.member_id=? and om.organization_id=? and om.status='ACTIVE' and om.role='USER'
            and o.kind='FACTORY' and cast(? as bigint) is null
            """,e.reporterMemberId(),e.organizationId(),e.complexId());
        for(var r:recipients){
            int changed=db.update("""
                INSERT INTO member_notifications(event_id,recipient_membership_id,recipient_role,complex_id,location_id,event_type,resource_id)
                VALUES (?,?,?,?,?,?,?) ON CONFLICT(event_id,recipient_membership_id) DO NOTHING
                """,e.eventId(),r.get("id"),r.get("role"),e.complexId(),e.locationId(),e.eventType(),e.reportId());
            if(changed>0)signals.publishEvent(new NotificationSignals.Changed(e.reporterMemberId()));
        }
        notifyAdministrators(e);
        return "ACCEPTED";
    }
    private String receiveHousehold(Event e){
        // Serialize with account reset (same member row lock); never infer current version.
        db.queryForList("select id from members where id=? for update",e.reporterMemberId());
        int inserted=db.update("insert into notification_event_receipts(event_id) values (?) on conflict do nothing",e.eventId());
        if(inserted==0)return "ACCEPTED";
        var recipients=db.queryForList("""
            select om.id,h.location_id from household_accounts h
            join members m on m.id=h.member_id and m.account_type='HOUSEHOLD' and not m.must_change_password
            join organization_members om on om.member_id=h.member_id and om.organization_id=h.organization_id and om.status='ACTIVE' and om.role='USER'
            join organizations o on o.id=h.organization_id and o.status='ACTIVE' and o.kind='BUILDING'
            join household_occupancies ho on ho.member_id=h.member_id and ho.occupancy_version=h.occupancy_version and ho.ended_at is null
            join complex_managements cm on cm.organization_id=h.organization_id and cm.complex_id=h.complex_id and cm.status='ACTIVE'
            join apartment_complexes c on c.id=h.complex_id and c.verification_status='VERIFIED'
            where h.member_id=? and h.organization_id=? and h.complex_id=? and h.location_id=?
              and h.occupancy_status='ACTIVE' and h.occupancy_version=?
            """,e.reporterMemberId(),e.organizationId(),e.complexId(),e.reporterHomeLocationId(),e.reporterOccupancyVersion());
        for(var r:recipients){
            int changed=db.update("""
                insert into member_notifications(event_id,recipient_membership_id,recipient_role,complex_id,location_id,event_type,resource_id,occupancy_version,recipient_home_location_id)
                values (?,?,'USER',?,?,?,?,?,?) on conflict(event_id,recipient_membership_id) do nothing
                """,e.eventId(),r.get("id"),e.complexId(),e.locationId(),e.eventType(),e.reportId(),e.reporterOccupancyVersion(),e.reporterHomeLocationId());
            if(changed>0)signals.publishEvent(new NotificationSignals.Changed(e.reporterMemberId(),e.reporterOccupancyVersion()));
        }
        notifyAdministrators(e);
        return "ACCEPTED";
    }
    private String receiveAssignment(Event e){
        if(e.assignedTechnicianId()==null||e.workOrderId()==null||e.reportId()!=null||!"WORK_ORDER_ASSIGNED".equals(e.eventType()))
            throw new IllegalArgumentException("Invalid assignment event");
        if(db.update("insert into notification_event_receipts(event_id) values (?) on conflict do nothing",e.eventId())==0)return "ACCEPTED";
        var recipients=db.queryForList("""
            select om.id,om.member_id from organization_members om
            join organizations o on o.id=om.organization_id and o.status='ACTIVE'
            join members m on m.id=om.member_id and m.account_type='PERSONAL' and m.email_verified=true
            where om.member_id=? and om.organization_id=? and om.status='ACTIVE' and om.role='TECHNICIAN'
            and ((o.kind='FACTORY' and cast(? as bigint) is null) or
              (o.kind='BUILDING' and exists(
                select 1 from member_complex_access a
                join complex_managements cm on cm.complex_id=a.complex_id and cm.organization_id=om.organization_id and cm.status='ACTIVE'
                join apartment_complexes c on c.id=a.complex_id and c.verification_status='VERIFIED'
                where a.organization_member_id=om.id and a.complex_id=? and a.status='ACTIVE' and a.access_scope='TECHNICIAN'
              )))
            """,e.assignedTechnicianId(),e.organizationId(),e.complexId(),e.complexId());
        for(var r:recipients){
            int changed=db.update("""
                insert into member_notifications(event_id,recipient_membership_id,recipient_role,complex_id,location_id,event_type,resource_id)
                values (?,?,'TECHNICIAN',?,?,?,?) on conflict(event_id,recipient_membership_id) do nothing
                """,e.eventId(),r.get("id"),e.complexId(),e.locationId(),e.eventType(),e.workOrderId());
            if(changed>0)signals.publishEvent(new NotificationSignals.Changed(((Number)r.get("member_id")).longValue()));
        }
        return "ACCEPTED";
    }
    private void notifyAdministrators(Event e){
        if(!"WORK_ORDER_REPORTED".equals(e.eventType()))return;
        // Staff receive facility work events, independent of reporter occupancy.
        // Match the personal inbox view's live organization/complex policy.
        var recipients=db.queryForList("""
            select om.id,om.member_id from organization_members om
            join organizations o on o.id=om.organization_id and o.status='ACTIVE'
            join members m on m.id=om.member_id and m.account_type='PERSONAL' and m.email_verified=true
            where om.organization_id=? and om.status='ACTIVE' and om.role='ADMIN' and not m.platform_admin
            and (exists(select 1 from organization_admin_owners own where own.organization_id=om.organization_id and own.owner_member_id=om.member_id)
              or exists(select 1 from organization_member_permissions g where g.organization_member_id=om.id
                and g.permission_code='REPORT_READ' and g.complex_id is not distinct from cast(? as bigint)))
            and ((o.kind='FACTORY' and cast(? as bigint) is null) or
              (o.kind='BUILDING' and exists(
                select 1 from member_complex_access a
                join complex_managements cm on cm.complex_id=a.complex_id and cm.organization_id=om.organization_id and cm.status='ACTIVE'
                join apartment_complexes c on c.id=a.complex_id and c.verification_status='VERIFIED'
                where a.organization_member_id=om.id and a.complex_id=? and a.status='ACTIVE' and a.access_scope='ADMIN'
              )))
            """,e.organizationId(),e.complexId(),e.complexId(),e.complexId());
        for(var r:recipients){
            int changed=db.update("""
                insert into member_notifications(event_id,recipient_membership_id,recipient_role,complex_id,location_id,event_type,resource_id)
                values (?,?,'ADMIN',?,?,?,?) on conflict(event_id,recipient_membership_id) do nothing
                """,e.eventId(),r.get("id"),e.complexId(),e.locationId(),e.eventType(),e.reportId());
            if(changed>0)signals.publishEvent(new NotificationSignals.Changed(((Number)r.get("member_id")).longValue()));
        }
    }
}
