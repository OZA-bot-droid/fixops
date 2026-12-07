package com.fixops.member.web;

import com.fixops.member.service.DirectResidentApplicationService;
import com.fixops.member.service.RequestRateLimiter;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.*;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.util.Map;

@RestController
@RequestMapping("/resident-enrollments/direct")
public class DirectResidentApplicationController {
    private final DirectResidentApplicationService service;
    private final RequestRateLimiter limiter;
    public DirectResidentApplicationController(DirectResidentApplicationService service, RequestRateLimiter limiter) {
        this.service=service; this.limiter=limiter;
    }
    private long actor(JwtAuthenticationToken token) { return Long.parseLong(token.getName()); }
    private void limit(String op,long actor,int perMember,int global) {
        limiter.check(op+"-global","all",global,60);
        limiter.check(op,Long.toString(actor),perMember,60);
    }
    private void page(int page,int size) {
        if(page<0||page>500||size<1||size>50) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"INVALID_INPUT");
    }
    public record Apply(@NotNull @Positive Long complexId,@NotNull @Positive Long locationId,
        @NotBlank @Size(max=40) String buildingNo,@NotBlank @Size(max=40) String unitNo) {}
    @GetMapping("/complexes")
    public ResponseEntity<Map<String,Object>> complexes(@RequestParam String q,
        @RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size,JwtAuthenticationToken token) {
        page(page,size); q=q.trim();
        if(q.length()<2||q.length()>200) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"INVALID_INPUT");
        long actor=actor(token); limit("direct-resident-search",actor,30,300);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Api.ok(service.complexes(actor,q,page,size)));
    }
    @GetMapping("/units")
    public ResponseEntity<Map<String,Object>> units(@RequestParam long complexId,JwtAuthenticationToken token) {
        if(complexId<=0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"INVALID_INPUT");
        long actor=actor(token); limit("direct-resident-units",actor,10,120);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Api.ok(service.units(actor,complexId)));
    }
    @PostMapping
    public ResponseEntity<Map<String,Object>> apply(@Valid @RequestBody Apply req,JwtAuthenticationToken token) {
        long actor=actor(token); limit("direct-resident-apply",actor,5,100);
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore())
            .body(Api.ok(service.apply(actor,req.complexId(),req.locationId(),req.buildingNo(),req.unitNo())));
    }
    @GetMapping("/mine")
    public ResponseEntity<Map<String,Object>> mine(@RequestParam(defaultValue="0") int page,
        @RequestParam(defaultValue="20") int size,JwtAuthenticationToken token) {
        page(page,size); long actor=actor(token); limit("direct-resident-mine",actor,30,300);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Api.ok(service.mine(actor,page,size)));
    }
}
