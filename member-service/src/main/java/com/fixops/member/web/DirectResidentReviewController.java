package com.fixops.member.web;
import com.fixops.member.service.DirectResidentReviewService;
import com.fixops.member.service.RequestRateLimiter;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.*;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.util.Map;
@RestController
@RequestMapping("/resident-enrollments/direct/review")
public class DirectResidentReviewController {
    private final DirectResidentReviewService service;
    private final RequestRateLimiter limiter;
    public DirectResidentReviewController(DirectResidentReviewService service,RequestRateLimiter limiter){this.service=service;this.limiter=limiter;}
    @GetMapping
    public ResponseEntity<Map<String,Object>> pending(@RequestParam long organizationId,@RequestParam long complexId,
        @RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size,JwtAuthenticationToken token){
        if(organizationId<=0||complexId<=0||page<0||page>500||size<1||size>50)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"INVALID_INPUT");
        long actor=Long.parseLong(token.getName());limiter.check("direct-review-list",Long.toString(actor),30,60);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Api.ok(service.pending(actor,organizationId,complexId,page,size)));
    }
    public record Decision(@NotNull @Positive Long organizationId,@NotNull @Positive Long complexId,@NotNull Boolean approve,
        boolean residenceConfirmed,@Size(max=100) String name,@Size(max=30) String contact){}
    @PatchMapping("/{id}")
    public ResponseEntity<Map<String,Object>> decide(@PathVariable long id,@Valid @RequestBody Decision req,JwtAuthenticationToken token){
        if(id<=0)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"INVALID_INPUT");
        long actor=Long.parseLong(token.getName());limiter.check("direct-review-decision",Long.toString(actor),10,60);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Api.ok(service.decide(actor,req.organizationId(),req.complexId(),id,req.approve(),req.residenceConfirmed(),req.name(),req.contact())));
    }
}
