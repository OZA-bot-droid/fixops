package com.fixops.member.web;

import com.fixops.member.service.HouseholdBatchService;
import org.springframework.http.*;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.*;
import java.util.*;

@RestController
@RequestMapping("/organizations/{org}/complexes/{complex}/household-accounts/batch")
public class HouseholdBatchController {
    private final HouseholdBatchService service;
    public HouseholdBatchController(HouseholdBatchService service){this.service=service;}
    private long actor(JwtAuthenticationToken token){return Long.parseLong(token.getName());}
    private ResponseEntity<Map<String,Object>> ok(Object value){return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Api.ok(value));}
    public record Request(UUID requestKey){}
    @PostMapping("/preview") public ResponseEntity<Map<String,Object>> preview(@PathVariable long org,@PathVariable long complex,JwtAuthenticationToken token){return ok(service.preview(actor(token),org,complex));}
    @PostMapping public ResponseEntity<Map<String,Object>> submit(@PathVariable long org,@PathVariable long complex,@RequestBody Request request,JwtAuthenticationToken token){return ResponseEntity.accepted().cacheControl(CacheControl.noStore()).body(Api.ok(service.submit(actor(token),org,complex,request.requestKey())));}
    @GetMapping public ResponseEntity<Map<String,Object>> latest(@PathVariable long org,@PathVariable long complex,JwtAuthenticationToken token){return ok(service.latest(actor(token),org,complex));}
    @GetMapping("/{id}") public ResponseEntity<Map<String,Object>> get(@PathVariable long org,@PathVariable long complex,@PathVariable UUID id,JwtAuthenticationToken token){return ok(service.get(actor(token),org,complex,id));}
    @GetMapping("/{id}/items") public ResponseEntity<Map<String,Object>> items(@PathVariable long org,@PathVariable long complex,@PathVariable UUID id,@RequestParam(defaultValue="ALL") String status,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="50") int size,JwtAuthenticationToken token){return ok(service.items(actor(token),org,complex,id,status,page,size));}
    @PostMapping("/{id}/cancel") public ResponseEntity<Map<String,Object>> cancel(@PathVariable long org,@PathVariable long complex,@PathVariable UUID id,JwtAuthenticationToken token){return ok(service.cancel(actor(token),org,complex,id));}
    @PostMapping("/{id}/retry") public ResponseEntity<Map<String,Object>> retry(@PathVariable long org,@PathVariable long complex,@PathVariable UUID id,JwtAuthenticationToken token){return ok(service.retry(actor(token),org,complex,id));}
}
