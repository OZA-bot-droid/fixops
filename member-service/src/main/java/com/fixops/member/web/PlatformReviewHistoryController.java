package com.fixops.member.web;

import com.fixops.member.service.PlatformReviewHistoryService;
import java.util.Map;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.*;

@RestController
public class PlatformReviewHistoryController {
    private final PlatformReviewHistoryService service;
    public PlatformReviewHistoryController(PlatformReviewHistoryService service) { this.service=service; }

    @GetMapping("/platform/organizations/history")
    public ResponseEntity<Map<String,Object>> organizations(JwtAuthenticationToken token,
            @RequestParam(defaultValue="ALL") String status,@RequestParam(defaultValue="") String q,
            @RequestParam(defaultValue="30") int days,@RequestParam(defaultValue="0") int page,
            @RequestParam(defaultValue="20") int size) {
        return response(token,"ORGANIZATION",status,q,days,page,size);
    }
    @GetMapping("/platform/complex-managements/history")
    public ResponseEntity<Map<String,Object>> complexes(JwtAuthenticationToken token,
            @RequestParam(defaultValue="ALL") String status,@RequestParam(defaultValue="") String q,
            @RequestParam(defaultValue="30") int days,@RequestParam(defaultValue="0") int page,
            @RequestParam(defaultValue="20") int size) {
        return response(token,"COMPLEX",status,q,days,page,size);
    }
    private ResponseEntity<Map<String,Object>> response(JwtAuthenticationToken token,String type,String status,String q,int days,int page,int size) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
            .body(Api.ok(service.read(Long.parseLong(token.getName()),type,status,q,days,page,size)));
    }
}
