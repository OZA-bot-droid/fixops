package com.fixops.workorder.common.security.client;

import com.fixops.workorder.common.response.BusinessException;
import com.fixops.workorder.common.response.ErrorCode;
import com.fixops.workorder.common.security.client.MemberAuthorizationClient.MemberNameContext;

import java.util.*;

/**
 * Request-local name lookup for already-authorized records. Never caches across
 * callers or scopes. Member still independently authorizes every batch.
 */
public final class ScopedMemberNames {
    public record Scope(Long organizationId, Long complexId, Long locationId) {}

    private final Map<Scope, Set<Long>> requested = new LinkedHashMap<>();
    private final Map<Scope, Map<Long, String>> resolved = new HashMap<>();

    public void add(Scope scope, Long... ids) {
        Set<Long> members = requested.computeIfAbsent(scope, ignored -> new LinkedHashSet<>());
        for (Long id : ids) {
            if (id != null) members.add(id);
        }
    }

    public void resolve(MemberAuthorizationClient client, String bearer, MemberNameContext context) {
        for (var entry : requested.entrySet()) {
            Scope scope = entry.getKey();
            List<Long> ids = new ArrayList<>(entry.getValue());
            Map<Long, String> names = new HashMap<>();
            try {
                for (int i = 0; i < ids.size(); i += 50) {
                    Long[] batch = ids.subList(i, Math.min(i + 50, ids.size())).toArray(Long[]::new);
                    Map<Long, String> result = client.getMemberNames(bearer, scope.organizationId(),
                            scope.complexId(), scope.locationId(), context, batch);
                    for (Long id : batch) {
                        String name = result.get(id);
                        if (name != null && !name.isBlank()) names.put(id, name);
                    }
                }
            } catch (BusinessException ex) {
                // Optional enrichment only: never return names from a denied or failed scope.
                // Primary resource authorization was already performed by the calling service.
                if (ex.getErrorCode() != ErrorCode.DEPENDENCY_UNAVAILABLE
                        && ex.getErrorCode() != ErrorCode.ORG_ACCESS_DENIED) throw ex;
                names.clear();
            }
            resolved.put(scope, Map.copyOf(names));
        }
    }

    public String get(Scope scope, Long id) {
        return id == null ? null : resolved.getOrDefault(scope, Map.of()).get(id);
    }
}
