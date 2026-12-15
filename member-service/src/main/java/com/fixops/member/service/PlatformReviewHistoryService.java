package com.fixops.member.service;

import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/** Read-only platform-wide review history. Never authorize from JWT role alone. */
@Service
public class PlatformReviewHistoryService {
    private final JdbcTemplate db;
    public PlatformReviewHistoryService(JdbcTemplate db) { this.db = db; }

    static final String PLATFORM_CHECK = "select exists(select 1 from members where id=? and account_type='PERSONAL' and platform_admin=true)";
    static final String SQL = """
        select cast(h.id as text) as id, h.review_type, h.organization_name, h.complex_name,
               h.organization_kind, h.applicant_name, h.reviewer_name, h.requested_at,
               h.reviewed_at,h.event_at,h.review_result,h.review_reason,h.road_address,h.kapt_code,
               h.address_collision_confirmed,h.source
        from platform_review_history h
        where h.review_type=?
          and (?='ALL' or h.review_result=?)
          and (?=0 or h.event_at >= now()-make_interval(days => ?))
          and (?='' or strpos(lower(concat_ws(' ',h.organization_name,h.complex_name,h.applicant_name,
                 h.reviewer_name,h.road_address,h.kapt_code)),?)>0)
        order by h.event_at desc,h.id desc limit ? offset ?
        """;

    @Transactional(readOnly=true)
    public Map<String,Object> read(long actor,String type,String status,String q,int days,int page,int size) {
        if(actor<=0 || type==null || !Set.of("ORGANIZATION","COMPLEX").contains(type)
            || status==null || !Set.of("ALL","ACTIVE","REJECTED","UNKNOWN").contains(status)
            || q==null || q.length()>100 || !Set.of(0,7,30,90).contains(days)
            || page<0 || page>100000 || size<1 || size>100)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"INVALID_INPUT");
        requirePlatform(actor);
        String query=q.strip().toLowerCase(Locale.ROOT);
        var rows=db.queryForList(SQL,type,status,status,days,days,query,query,size+1,(long)page*size);
        requirePlatform(actor);
        return Map.of("items",List.copyOf(rows.subList(0,Math.min(size,rows.size()))),
            "hasNext",rows.size()>size,"page",page,"size",size);
    }
    private void requirePlatform(long actor) {
        if(!Boolean.TRUE.equals(db.queryForObject(PLATFORM_CHECK,Boolean.class,actor)))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,"PLATFORM_ADMIN_REQUIRED");
    }
}
