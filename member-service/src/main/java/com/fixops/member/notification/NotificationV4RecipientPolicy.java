package com.fixops.member.notification;

import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Member-owned eligibility only. A positive match does not prove the source
 * resource exists or the candidate is its participant. No event admission here.
 */
@Component
class NotificationV4RecipientPolicy {
    private final JdbcTemplate db;
    NotificationV4RecipientPolicy(JdbcTemplate db){this.db=db;}
    record Recipient(long membershipId,long memberId,String role){}

    // Asset read is complex-scoped; inventory read is organization-scoped.
    // Do not use an arbitrary publisher-provided permission or a role wildcard.
    List<Recipient> staffCandidates(NotificationEventV4Decoder.Event event){
        return switch(event.type()){
            case ASSET_REGISTERED -> assetStaff(event.organizationId(),event.complexId());
            case INVENTORY_REQUESTED -> inventoryAdministrators(event.organizationId(),event.complexId());
            default -> List.of();
        };
    }
    private List<Recipient> assetStaff(long org,Long complex){
        return db.query("""
            select om.id,om.member_id,om.role from organization_members om
            join organizations o on o.id=om.organization_id and o.status='ACTIVE'
            join members m on m.id=om.member_id and m.account_type='PERSONAL'
                and m.email_verified and not m.platform_admin
            where om.organization_id=? and om.status='ACTIVE' and om.role in ('ADMIN','TECHNICIAN')
            and ((o.kind='FACTORY' and cast(? as bigint) is null)
                or (o.kind='BUILDING' and exists(
                    select 1 from member_complex_access a
                    join complex_managements cm on cm.organization_id=o.id and cm.complex_id=a.complex_id and cm.status='ACTIVE'
                    join apartment_complexes c on c.id=a.complex_id and c.verification_status='VERIFIED'
                    where a.organization_member_id=om.id and a.complex_id=? and a.status='ACTIVE' and a.access_scope=om.role)))
            and (om.role='TECHNICIAN' or exists(select 1 from organization_admin_owners own
                    where own.organization_id=o.id and own.owner_member_id=om.member_id)
                or exists(select 1 from organization_member_permissions g
                    where g.organization_member_id=om.id and g.permission_code='ASSET_READ'
                    and g.complex_id is not distinct from cast(? as bigint)))
            order by om.id
            """,(rs,i)->new Recipient(rs.getLong(1),rs.getLong(2),rs.getString(3)),org,complex,complex,complex);
    }
    private List<Recipient> inventoryAdministrators(long org,Long complex){
        // Organization-wide read permission is NOT a complex-specific permission.
        // If a complex context is present, require verified active management.
        return db.query("""
            select om.id,om.member_id,om.role from organization_members om
            join organizations o on o.id=om.organization_id and o.status='ACTIVE'
            join members m on m.id=om.member_id and m.account_type='PERSONAL'
                and m.email_verified and not m.platform_admin
            where om.organization_id=? and om.status='ACTIVE' and om.role='ADMIN'
            and ((o.kind='FACTORY' and cast(? as bigint) is null)
                or (o.kind='BUILDING' and (cast(? as bigint) is null or exists(
                    select 1 from complex_managements cm join apartment_complexes c
                    on c.id=cm.complex_id and c.verification_status='VERIFIED'
                    where cm.organization_id=o.id and cm.complex_id=? and cm.status='ACTIVE'))))
            and (exists(select 1 from organization_admin_owners own
                    where own.organization_id=o.id and own.owner_member_id=om.member_id)
                or exists(select 1 from organization_member_permissions g
                    where g.organization_member_id=om.id and g.permission_code='PART_REQUEST_READ' and g.complex_id is null))
            order by om.id
            """,(rs,i)->new Recipient(rs.getLong(1),rs.getLong(2),rs.getString(3)),org,complex,complex,complex);
    }
}
