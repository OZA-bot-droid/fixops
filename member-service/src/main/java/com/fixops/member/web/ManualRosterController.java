package com.fixops.member.web;

import com.fixops.member.service.ResidentEnrollmentService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.*;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.*;
import java.util.Map;

@RestController
@RequestMapping("/complexes/{complexId}/roster-entries")
public class ManualRosterController {
    private final ResidentEnrollmentService service;
    public ManualRosterController(ResidentEnrollmentService service){this.service=service;}
    public record Entry(@NotBlank @Size(max=40) String buildingNo,
        @NotBlank @Size(max=40) String unitNo,
        @NotBlank @Size(max=100) String name,
        @NotBlank @Size(max=30) String contact){}
    @PostMapping
    public ResponseEntity<Map<String,Object>> create(@PathVariable long complexId,
        @Valid @RequestBody Entry req, JwtAuthenticationToken user){
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore())
            .body(Api.ok(service.registerManual(Long.parseLong(user.getName()),complexId,
                req.buildingNo(),req.unitNo(),req.name(),req.contact())));
    }
}
