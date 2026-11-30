package com.fixops.member.web;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.*;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.util.Map;

@RestController
@RequestMapping("/members/my-applications")
public class MyApplicationsController {
    private final JdbcTemplate db;
    public MyApplicationsController(JdbcTemplate db) { this.db = db; }

    @GetMapping("/joins")
    public ResponseEntity<Map<String,Object>> joins(JwtAuthenticationToken token,
            @RequestParam(defaultValue="0") int page,
            @RequestParam(defaultValue="20") int size) {
        if (page < 0 || size < 1 || size > 100)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "INVALID_INPUT");
        long actor = Long.parseLong(token.getName());
        var rows = db.queryForList("""
            select j.id,j.organization_id,o.name as organization_name,j.status,j.created_at,j.reviewed_at
            from join_requests j join organizations o on o.id=j.organization_id
            where j.member_id=? order by j.id desc limit ? offset ?
            """, actor,size,(long)page*size);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Api.ok(rows));
    }
}
