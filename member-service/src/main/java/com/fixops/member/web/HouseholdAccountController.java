package com.fixops.member.web;
import com.fixops.member.service.HouseholdAccountService;
import com.fixops.member.service.HouseholdLifecycleService;
import org.springframework.http.*;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.util.Map;

@RestController
@RequestMapping("/organizations/{org}/complexes/{complex}/household-accounts")
public class HouseholdAccountController {
    private final HouseholdAccountService service;
    private final HouseholdLifecycleService lifecycle;
    public HouseholdAccountController(HouseholdAccountService service,HouseholdLifecycleService lifecycle){this.service=service;this.lifecycle=lifecycle;}
    private long actor(JwtAuthenticationToken token){return Long.parseLong(token.getName());}
    private ResponseEntity<Map<String,Object>> response(Object data){return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Api.ok(data));}
    @GetMapping
    public ResponseEntity<Map<String,Object>> list(@PathVariable long org,@PathVariable long complex,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size,JwtAuthenticationToken token){
        if(page<0||size<1||size>100)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"INVALID_INPUT");
        return response(service.list(actor(token),org,complex,page,size));
    }
    @GetMapping("/search")
    public ResponseEntity<Map<String,Object>> search(@PathVariable long org,@PathVariable long complex,
        @RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size,
        @RequestParam(defaultValue="") String q,@RequestParam(defaultValue="ALL") String status,JwtAuthenticationToken token){
        return response(service.search(actor(token),org,complex,page,size,q,status));
    }
    @PostMapping("/generate")
    public ResponseEntity<Map<String,Object>> generate(@PathVariable long org,@PathVariable long complex,JwtAuthenticationToken token){return response(service.generate(actor(token),org,complex));}
    @PostMapping("/{member}/reset")
    public ResponseEntity<Map<String,Object>> reset(@PathVariable long org,@PathVariable long complex,@PathVariable long member,JwtAuthenticationToken token){return response(lifecycle.reset(actor(token),org,complex,member));}
    @PostMapping("/{member}/activation-code")
    public ResponseEntity<Map<String,Object>> issue(@PathVariable long org,@PathVariable long complex,@PathVariable long member,@RequestBody HouseholdAccountService.IssueRequest request,JwtAuthenticationToken token){return response(service.issue(actor(token),org,complex,member,request));}
}
