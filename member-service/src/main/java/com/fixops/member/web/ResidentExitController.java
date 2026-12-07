package com.fixops.member.web;
import com.fixops.member.service.ResidentExitService;
import com.fixops.member.service.RequestRateLimiter;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.*;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.util.Map;
@RestController
@RequestMapping("/resident-enrollments/management")
public class ResidentExitController {
    private final ResidentExitService service;private final RequestRateLimiter limiter;
    public ResidentExitController(ResidentExitService service,RequestRateLimiter limiter){this.service=service;this.limiter=limiter;}
    @GetMapping
    public ResponseEntity<Map<String,Object>> list(@RequestParam long organizationId,@RequestParam long complexId,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size,@RequestParam(defaultValue="") String q,JwtAuthenticationToken token){
        if(organizationId<=0||complexId<=0||page<0||page>10000||size<1||size>50||q.length()>100)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"INVALID_INPUT");
        long actor=Long.parseLong(token.getName());limiter.check("resident-exit-list",Long.toString(actor),30,60);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Api.ok(service.list(actor,organizationId,complexId,page,size,q.strip())));
    }
    public record Decision(@NotNull @Positive Long organizationId,@NotNull @Positive Long complexId,@Positive Long expectedConnectionId,@NotNull @Pattern(regexp="MOVE_OUT|DISCONNECT") String action,boolean confirmed){}
    @PatchMapping("/{id}")
    public ResponseEntity<Map<String,Object>> exit(@PathVariable long id,@Valid @RequestBody Decision req,JwtAuthenticationToken token){
        if(id<=0)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"INVALID_INPUT");
        long actor=Long.parseLong(token.getName());limiter.check("resident-exit-decision",Long.toString(actor),10,60);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Api.ok(service.exit(actor,req.organizationId(),req.complexId(),id,req.expectedConnectionId(),req.action(),req.confirmed())));
    }
}
