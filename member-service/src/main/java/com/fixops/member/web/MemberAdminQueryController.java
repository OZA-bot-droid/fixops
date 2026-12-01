package com.fixops.member.web;

import java.util.Map;
import java.util.Set;
import com.fixops.member.service.MemberAdminQueryService;
import org.springframework.http.*;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/organizations/{orgId}")
public class MemberAdminQueryController {
    private final MemberAdminQueryService service;
    public MemberAdminQueryController(MemberAdminQueryService service) { this.service=service; }
    private void validate(long org,int page,int size) {
        if(org<=0||page<0||size<1||size>100) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"INVALID_INPUT");
    }
    private ResponseEntity<Map<String,Object>> ok(Object data) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Api.ok(data));
    }
    @GetMapping("/audit-logs")
    public ResponseEntity<Map<String,Object>> audit(@PathVariable long orgId,
        @RequestParam(defaultValue="") String operation,@RequestParam(defaultValue="30") int days,
        @RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size,JwtAuthenticationToken token) {
        validate(orgId,page,size);
        if(!Set.of(0,7,30,90).contains(days)||(!operation.isEmpty()&&!operation.matches("[A-Z][A-Z0-9_]{0,79}")))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"INVALID_INPUT");
        return ok(service.audit(orgId,Long.parseLong(token.getName()),operation,days,page,size));
    }
    @GetMapping("/members/{memberId}/detail")
    public ResponseEntity<Map<String,Object>> detail(@PathVariable long orgId,@PathVariable long memberId,
        @RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size,JwtAuthenticationToken token) {
        validate(orgId,page,size);
        if(memberId<=0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"INVALID_INPUT");
        return ok(service.detail(orgId,Long.parseLong(token.getName()),memberId,page,size));
    }
}
