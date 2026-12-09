package com.fixops.member.web;

import com.fixops.member.service.MembershipService;
import com.fixops.member.service.AdminInvitationMailer;
import com.fixops.member.service.RequestRateLimiter;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.*;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.util.Map;

@RestController
public class MembershipController {
    private final MembershipService service;
    private final AdminInvitationMailer mailer;
    private final RequestRateLimiter limiter;
    public MembershipController(MembershipService service,AdminInvitationMailer mailer,RequestRateLimiter limiter) {
        this.service=service;this.mailer=mailer;this.limiter=limiter;
    }
    private long actor(JwtAuthenticationToken token) { return Long.parseLong(token.getName()); }
    private void page(int page,int size) {
        if(page<0||size<1||size>100) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"INVALID_INPUT");
    }
    public record Decision(@NotNull Boolean approve) {}
    public record Invite(@NotBlank @Email @Size(max=255) String email,@NotBlank String role,@Size(max=100) java.util.List<@NotNull @Positive Long> complexIds) {
        public Invite(String email,String role){this(email,role,null);}
    }
    public record ScopeChange(@NotBlank String expectedScopeVersion,@NotNull @Size(max=100) java.util.List<@NotNull @Positive Long> complexIds) {}
    public record Accept(@NotBlank @Size(max=128) String token) { @Override public String toString(){return "Accept[redacted]";} }
    public record Role(@NotBlank String role) {}

    @GetMapping("/organizations")
    public Map<String,Object> search(@RequestParam(defaultValue="") String q,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size) {
        page(page,size);
        if(q.length()>200) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"INVALID_INPUT");
        return Api.ok(service.search(q,page,size));
    }
    @PostMapping("/organizations/{id}/join-requests")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> request(@PathVariable long id,JwtAuthenticationToken token) {
        return Api.ok(service.request(id,actor(token)));
    }
    @GetMapping("/organizations/{id}/join-requests")
    public Map<String,Object> pending(@PathVariable long id,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size,JwtAuthenticationToken token) {
        page(page,size); return Api.ok(service.pending(id,actor(token),page,size));
    }
    @GetMapping("/organizations/{id}/join-requests/mine")
    public Map<String,Object> mine(@PathVariable long id,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size,JwtAuthenticationToken token) {
        page(page,size); return Api.ok(service.mine(id,actor(token),page,size));
    }
    @PatchMapping("/organizations/{id}/join-requests/{requestId}/decision")
    public Map<String,Object> decide(@PathVariable long id,@PathVariable long requestId,@Valid @RequestBody Decision req,JwtAuthenticationToken token) {
        return Api.ok(service.decide(id,actor(token),requestId,req.approve()));
    }
    @PostMapping("/organizations/{id}/invitations")
    @ResponseStatus(HttpStatus.CREATED)
    public ResponseEntity<Map<String,Object>> invite(@PathVariable long id,@Valid @RequestBody Invite req,JwtAuthenticationToken token) {
        long caller=actor(token);
        boolean admin="ADMIN".equals(req.role());
        if(admin)limiter.check("admin-invitation-issue",Long.toString(caller),10,60);
        var result=service.invite(id,caller,req.email(),req.role(),req.complexIds()==null?java.util.List.of():req.complexIds());
        if(admin){
            // Service transaction already committed. Delivery failure does not undo invitation.
            var response=new java.util.LinkedHashMap<String,Object>(result);
            response.put("emailSubmitted",mailer.send(req.email().trim().toLowerCase(java.util.Locale.ROOT),(String)result.get("token")));
            response.put("status","INVITED");
            result=response;
        }
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore()).body(Api.ok(result));
    }
    @PostMapping("/invitations/accept")
    public ResponseEntity<Map<String,Object>> accept(@Valid @RequestBody Accept req,JwtAuthenticationToken token) {
        long caller=actor(token);
        limiter.check("organization-invitation-accept",Long.toString(caller),30,60);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Api.ok(service.accept(caller,req.token())));
    }
    @GetMapping("/organizations/{id}/admin-invitations")
    public ResponseEntity<Map<String,Object>> adminInvitations(@PathVariable long id,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size,@RequestParam(defaultValue="all") String view,JwtAuthenticationToken token){
        page(page,size);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Api.ok("all".equals(view)?service.adminInvitations(id,actor(token),page,size):service.adminInvitations(id,actor(token),page,size,view)));
    }
    @PatchMapping("/organizations/{id}/admin-invitations/{invitation}/revoke")
    public ResponseEntity<Map<String,Object>> revokeAdminInvitation(@PathVariable long id,@PathVariable long invitation,JwtAuthenticationToken token){
        long caller=actor(token);
        limiter.check("admin-invitation-revoke",Long.toString(caller),10,60);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Api.ok(service.revokeAdminInvitation(id,caller,invitation)));
    }
    @GetMapping("/organizations/{id}/admin-invitations/{invitation}/scope")
    public ResponseEntity<Map<String,Object>> adminScope(@PathVariable long id,@PathVariable long invitation,JwtAuthenticationToken token){
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Api.ok(service.adminInvitationScope(id,actor(token),invitation)));
    }
    @PatchMapping("/organizations/{id}/admin-invitations/{invitation}/scope")
    public ResponseEntity<Map<String,Object>> changeAdminScope(@PathVariable long id,@PathVariable long invitation,@Valid @RequestBody ScopeChange req,JwtAuthenticationToken token){
        long caller=actor(token);
        limiter.check("admin-invitation-scope",Long.toString(caller),10,60);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Api.ok(service.replaceAdminInvitationScope(id,caller,invitation,req.expectedScopeVersion(),req.complexIds())));
    }
    @GetMapping("/organizations/{id}/members")
    public Map<String,Object> members(@PathVariable long id,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size,
            @RequestParam(defaultValue="") String q,@RequestParam(defaultValue="") String role,
            @RequestParam(defaultValue="ACTIVE") String status,JwtAuthenticationToken token) {
        page(page,size); return Api.ok(service.listMembers(id,actor(token),page,size,q.trim(),role,status));
    }
    @DeleteMapping("/organizations/{id}/members/{memberId}")
    public Map<String,Object> deactivate(@PathVariable long id,@PathVariable long memberId,JwtAuthenticationToken token){
        return Api.ok(service.deactivate(id,actor(token),memberId));
    }
    @DeleteMapping("/organizations/{id}/members/me")
    public Map<String,Object> leave(@PathVariable long id,JwtAuthenticationToken token){
        long member=actor(token);
        return Api.ok(service.deactivate(id,member,member));
    }
    @PatchMapping("/organizations/{id}/members/{memberId}/role")
    public Map<String,Object> role(@PathVariable long id,@PathVariable long memberId,@Valid @RequestBody Role req,JwtAuthenticationToken token) {
        return Api.ok(service.changeRole(id,actor(token),memberId,req.role()));
    }
}
