package com.fixops.member.web;

import com.fixops.member.service.EmailFindService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import java.util.*;

@RestController
@RequestMapping("/members/email/find")
public class EmailFindController {
    private final EmailFindService service;
    public EmailFindController(EmailFindService service){this.service=service;}
    public record Request(@NotBlank @Size(max=30) String phone){}
    public record Verify(@NotBlank @Size(max=100) String name,@NotBlank @Size(max=30) String phone,
                         @NotNull UUID challengeId,@NotBlank @Pattern(regexp="[0-9]{6}") String code){}
    private ResponseEntity<Map<String,Object>> result(Map<String,Object> data){
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Api.ok(data));
    }
    @PostMapping("/request") public ResponseEntity<Map<String,Object>> request(@Valid @RequestBody Request req){
        return result(service.request(req.phone()));
    }
    @PostMapping("/verify") public ResponseEntity<Map<String,Object>> verify(@Valid @RequestBody Verify req){
        return result(service.verify(req.name(),req.phone(),req.challengeId(),req.code()));
    }
}
