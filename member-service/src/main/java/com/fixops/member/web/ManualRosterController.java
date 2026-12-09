package com.fixops.member.web;

import com.fixops.member.service.ManualRosterService;
import com.fixops.member.service.RosterEntryManagementService;
import com.fixops.member.service.RequestRateLimiter;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.*;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.util.Map;

@RestController
@RequestMapping("/complexes/{complexId}/roster-entries")
public class ManualRosterController {
    private final ManualRosterService service;
    private final RosterEntryManagementService entryManagement;
    private final RequestRateLimiter limiter;

    public ManualRosterController(ManualRosterService service, RosterEntryManagementService entryManagement, RequestRateLimiter limiter) {
        this.service = service;
        this.entryManagement = entryManagement;
        this.limiter = limiter;
    }

    private long actor(JwtAuthenticationToken token) { return Long.parseLong(token.getName()); }
    private void requirePositive(long complexId) {
        if (complexId <= 0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "INVALID_INPUT");
    }

    public record Entry(@NotBlank @Size(max=40) String buildingNo,
        @NotBlank @Size(max=40) String unitNo,
        @NotBlank @Size(max=100) String name,
        @NotBlank @Size(max=30) String contact) {}

    @PostMapping
    public ResponseEntity<Map<String,Object>> create(@PathVariable long complexId,
        @Valid @RequestBody Entry req, JwtAuthenticationToken user) {
        requirePositive(complexId);
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore())
            .body(Api.ok(service.registerManual(actor(user), complexId, req.buildingNo(), req.unitNo(), req.name(), req.contact())));
    }

    @GetMapping
    public ResponseEntity<Map<String,Object>> list(@PathVariable long complexId,
        @RequestParam long organizationId, @RequestParam(defaultValue="0") int page,
        @RequestParam(defaultValue="20") int size, @RequestParam(defaultValue="") String q,
        JwtAuthenticationToken token) {
        requirePositive(complexId);
        if (organizationId <= 0 || page < 0 || page > 10000 || size < 1 || size > 50 || q.length() > 100)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "INVALID_INPUT");
        long actor = actor(token);
        // Preserve existing per-user rate limits.
        limiter.check("resident-exit-list", Long.toString(actor), 30, 60);
        var items = entryManagement.list(actor, organizationId, complexId, page, size, q.strip());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Api.ok(items));
    }

    public record MoveOut(@NotNull @Positive Long organizationId, boolean confirmed) {}

    @PatchMapping("/{id}/move-out")
    public ResponseEntity<Map<String,Object>> moveOut(@PathVariable long complexId, @PathVariable long id,
        @Valid @RequestBody MoveOut req, JwtAuthenticationToken token) {
        requirePositive(complexId);
        requirePositive(id);
        long actor = actor(token);
        limiter.check("resident-exit-decision", Long.toString(actor), 10, 60);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Api.ok(
            entryManagement.moveOut(actor, req.organizationId(), complexId, id, req.confirmed())));
    }
}
