package com.fixops.member.notification;

import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** Local eligibility only. Source-side participant and resource ACL checks remain mandatory. */
@Component
class NotificationV4PersonalRecipientPolicy {
    private final JdbcTemplate db;
    NotificationV4PersonalRecipientPolicy(JdbcTemplate db){this.db=db;}
    record Recipient(long membershipId,long memberId,String role,Long occupancyVersion,Long homeLocationId){}

    List<Recipient> candidates(NotificationEventV4Decoder.Event e){
        return switch(e.type()){
            case INVENTORY_REQUEST_DECIDED -> {
                if(!(e.subject() instanceof NotificationEventV4Decoder.Decision s))yield List.of();
                yield personal(e,s.requesterMemberId(),"PART_REQUEST_READ",true,false,true);
            }
            case AI_DOCUMENT_INDEXED -> {
                if(!(e.subject() instanceof NotificationEventV4Decoder.Requester s))yield List.of();
                yield personal(e,s.requesterMemberId(),"AI_DOCUMENT_READ",false,false,false);
            }
            case BOOKING_CONFIRMED -> {
                if(!(e.subject() instanceof NotificationEventV4Decoder.Booking s))yield List.of();
                if(s.occupancyVersion()!=null||s.homeLocationId()!=null)
                    yield household(e,s);
                yield personal(e,s.requesterMemberId(),"BOOKING_READ",true,true,false);
            }
            // A pending or rejected join applicant has no eligible active membership inbox.
            default -> List.of();
        };
    }

    private List<Recipient> personal(NotificationEventV4Decoder.Event e,long target,String permission,
                                      boolean technician,boolean factoryUser,boolean inventory){
        // Catalog scope decides the grant key. Inventory's complex is context only for ADMIN.
        // Other building staff must hold exact active complex access.
        return db.query("""
            select om.id,om.member_id,om.role from organization_members om
            join organizations o on o.id=om.organization_id and o.status='ACTIVE'
            join members m on m.id=om.member_id and m.account_type='PERSONAL'
                and m.email_verified and not m.platform_admin
            join admin_permission_catalog p on p.code=?
            cross join (select cast(? as bigint) complex_id,cast(? as boolean) inventory,
                cast(? as boolean) technician,cast(? as boolean) factory_user) ctx
            where om.organization_id=? and om.member_id=? and om.status='ACTIVE'
            and ((o.kind='FACTORY' and ctx.complex_id is null and p.factory_allowed)
              or (o.kind='BUILDING' and (
                (ctx.inventory and om.role='ADMIN' and (ctx.complex_id is null or exists(
                    select 1 from complex_managements cm join apartment_complexes c
                      on c.id=cm.complex_id and c.verification_status='VERIFIED'
                    where cm.organization_id=o.id and cm.complex_id=ctx.complex_id and cm.status='ACTIVE')))
                or (ctx.inventory and ctx.complex_id is null and om.role='TECHNICIAN' and exists(
                    select 1 from member_complex_access a join complex_managements cm on cm.organization_id=o.id and cm.complex_id=a.complex_id and cm.status='ACTIVE'
                    join apartment_complexes c on c.id=a.complex_id and c.verification_status='VERIFIED'
                    where a.organization_member_id=om.id and a.status='ACTIVE' and a.access_scope='TECHNICIAN'))
                or (om.role in ('ADMIN','TECHNICIAN') and exists(
                    select 1 from member_complex_access a
                    join complex_managements cm on cm.organization_id=o.id and cm.complex_id=a.complex_id and cm.status='ACTIVE'
                    join apartment_complexes c on c.id=a.complex_id and c.verification_status='VERIFIED'
                    where a.organization_member_id=om.id and a.complex_id=ctx.complex_id
                      and a.status='ACTIVE' and a.access_scope=om.role)))))
            and ((om.role='TECHNICIAN' and ctx.technician)
              or (om.role='USER' and ctx.factory_user and o.kind='FACTORY')
              or (om.role='ADMIN' and (
                exists(select 1 from organization_admin_owners own where own.organization_id=o.id and own.owner_member_id=om.member_id)
                or exists(select 1 from organization_member_permissions g
                    where g.organization_member_id=om.id and g.permission_code=p.code
                    and g.complex_id is not distinct from
                        case when o.kind='BUILDING' and p.building_scope='COMPLEX' then ctx.complex_id else null end))))
            """,(rs,i)->new Recipient(rs.getLong(1),rs.getLong(2),rs.getString(3),null,null),
            permission,e.complexId(),inventory,technician,factoryUser,e.organizationId(),target);
    }

    private List<Recipient> household(NotificationEventV4Decoder.Event e,NotificationEventV4Decoder.Booking s){
        if(e.complexId()==null||s.occupancyVersion()==null||s.homeLocationId()==null)return List.of();
        return db.query("""
            select om.id,h.member_id,h.occupancy_version,h.location_id
            from household_accounts h
            join members m on m.id=h.member_id and m.account_type='HOUSEHOLD'
                and not m.must_change_password and not m.platform_admin
            join organization_members om on om.member_id=h.member_id and om.organization_id=h.organization_id
                and om.status='ACTIVE' and om.role='USER'
            join organizations o on o.id=h.organization_id and o.status='ACTIVE' and o.kind='BUILDING'
            join household_occupancies ho on ho.member_id=h.member_id and ho.occupancy_version=h.occupancy_version and ho.ended_at is null
            join complex_managements cm on cm.organization_id=h.organization_id and cm.complex_id=h.complex_id and cm.status='ACTIVE'
            join apartment_complexes c on c.id=h.complex_id and c.verification_status='VERIFIED'
            where h.member_id=? and h.organization_id=? and h.complex_id=? and h.location_id=?
                and h.occupancy_version=? and h.occupancy_status='ACTIVE'
            """,(rs,i)->new Recipient(rs.getLong(1),rs.getLong(2),"USER",rs.getLong(3),rs.getLong(4)),
            s.requesterMemberId(),e.organizationId(),e.complexId(),s.homeLocationId(),s.occupancyVersion());
    }
}
