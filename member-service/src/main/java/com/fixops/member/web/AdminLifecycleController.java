package com.fixops.member.web;
import com.fixops.member.service.AdminLifecycleService;
import com.fixops.member.service.AdminInvitationPermissionService;
import com.fixops.member.service.RequestRateLimiter;
import java.util.List;
import java.util.Map;
import org.springframework.http.*;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/organizations/{org}/admin-lifecycle")
public class AdminLifecycleController {
 private final AdminLifecycleService service;
 private final RequestRateLimiter limiter;
 public AdminLifecycleController(AdminLifecycleService service,RequestRateLimiter limiter){this.service=service;this.limiter=limiter;}
 private long actor(JwtAuthenticationToken token){
  if(token!=null&&"PERSONAL".equals(token.getToken().getClaimAsString("account_type"))&&!token.getToken().hasClaim("occupancy_version")){
   try{long id=Long.parseLong(token.getName());if(id>0)return id;}catch(NumberFormatException ignored){}
  }
  throw new ResponseStatusException(HttpStatus.FORBIDDEN,"ORG_ACCESS_DENIED");
 }
 @GetMapping
 public ResponseEntity<Map<String,Object>> status(@PathVariable long org,JwtAuthenticationToken token){
  long id=actor(token);limiter.check("admin-lifecycle-read",Long.toString(id),30,60);
  return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Api.ok(service.status(org,id)));
 }
 // Hard gate, intentionally not an environment switch. 6.7.5n must replace this
 // contract after migration, security and rollback validation. No mutation invoked.
 private void requireDisabled(long org,JwtAuthenticationToken token){
  long id=actor(token);limiter.check("admin-lifecycle-write",Long.toString(id),10,60);
  service.status(org,id);
  throw new ResponseStatusException(HttpStatus.CONFLICT,"INVALID_STATE_TRANSITION");
 }
 private long requireEnabled(long org,JwtAuthenticationToken token){
  long id=actor(token);limiter.check("admin-lifecycle-write",Long.toString(id),10,60);
  if(!Boolean.TRUE.equals(service.status(org,id).get("enabled")))throw new ResponseStatusException(HttpStatus.CONFLICT,"INVALID_STATE_TRANSITION");
  return id;
 }
 public record Activation(String expectedScopeVersion){}
 @PostMapping("/invitations/{invitation}/activate")
 public ResponseEntity<Map<String,Object>> activate(@PathVariable long org,@PathVariable long invitation,@RequestBody Activation request,JwtAuthenticationToken token){
  long id=requireEnabled(org,token);
  return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Api.ok(service.activate(org,id,invitation,request.expectedScopeVersion())));
 }
 @GetMapping("/{target}")
 public ResponseEntity<Map<String,Object>> current(@PathVariable long org,@PathVariable long target,JwtAuthenticationToken token){
  long id=actor(token);limiter.check("admin-lifecycle-read",Long.toString(id),30,60);
  return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Api.ok(service.currentState(org,id,target)));
 }
 public record Change(AdminLifecycleService.State expected,List<Long> complexIds,List<AdminInvitationPermissionService.Selection> selections){}
 @PatchMapping("/{target}/permissions")
 public void replace(@PathVariable long org,@PathVariable long target,@RequestBody Change request,JwtAuthenticationToken token){long id=requireEnabled(org,token);service.replace(org,id,target,request.expected(),request.complexIds(),request.selections());}
 @PostMapping("/{target}/revoke")
 public void revoke(@PathVariable long org,@PathVariable long target,@RequestBody AdminLifecycleService.State expected,JwtAuthenticationToken token){long id=requireEnabled(org,token);service.revoke(org,id,target,expected);}
 @PostMapping("/{target}/transfer")
 public void transfer(@PathVariable long org,@PathVariable long target,@RequestBody AdminLifecycleService.State expected,JwtAuthenticationToken token){requireDisabled(org,token);}
}
