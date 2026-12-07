package com.fixops.member.web;

import com.fixops.member.service.MemberPhoneService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.*;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.util.*;

@RestController
@RequestMapping("/members/phone")
public class MemberPhoneController {
    private final MemberPhoneService service;
    public MemberPhoneController(MemberPhoneService service){this.service=service;}
    public record Request(@NotBlank @Size(max=30) String phone,@NotBlank @Size(max=100) String currentPassword){}
    public record Verify(@NotBlank @Size(max=30) String phone,@NotBlank @Size(max=100) String currentPassword,
                         @NotNull UUID challengeId,@NotBlank @Pattern(regexp="[0-9]{6}") String code){}
    private long member(JwtAuthenticationToken user){return Long.parseLong(user.getName());}
    private UUID sid(JwtAuthenticationToken user){return UUID.fromString(user.getToken().getClaimAsString("sid"));}
    private ResponseEntity<Map<String,Object>> result(Map<String,Object> data){return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Api.ok(data));}
    @GetMapping public ResponseEntity<Map<String,Object>> status(JwtAuthenticationToken user){return result(service.status(member(user)));}
    @PostMapping("/request") public ResponseEntity<Map<String,Object>> request(@Valid @RequestBody Request req,JwtAuthenticationToken user){
        return result(service.request(member(user),sid(user),req.phone(),req.currentPassword()));
    }
    @PostMapping("/verify") public ResponseEntity<Map<String,Object>> verify(@Valid @RequestBody Verify req,JwtAuthenticationToken user){
        var data=service.verify(member(user),sid(user),req.phone(),req.currentPassword(),req.challengeId(),req.code());
        if(!Boolean.TRUE.equals(data.get("verified"))) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"INVALID_INPUT");
        return result(data);
    }
}
