package com.fixops.member.service;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/** Exact service-to-permission allowlist; no prefix, wildcard or implicit grant. */
public final class ServicePermissionPolicy {
    private ServicePermissionPolicy() {}
    private static final Map<String,Set<String>> ALLOWED=Map.of(
        "asset",Set.of("LOCATION_READ","LOCATION_WRITE","ASSET_READ","ASSET_WRITE"),
        "workorder",Set.of("REPORT_READ","REPORT_MANAGE","WORKORDER_READ","WORKORDER_WRITE",
            "WORKORDER_ASSIGN","WORKORDER_APPROVE","BOOKING_READ","BOOKING_WRITE","BOOKING_APPROVE","STATISTICS_READ"),
        "inventory",Set.of("PART_READ","PART_WRITE","STOCK_READ","STOCK_WRITE",
            "PART_REQUEST_READ","PART_REQUEST_WRITE","PART_REQUEST_APPROVE"),
        "ai",Set.of("AI_CHAT","AI_DOCUMENT_READ","AI_DOCUMENT_WRITE")
    );
    public static void require(String service,List<String> codes){
        var allowed=service==null?null:ALLOWED.get(service);
        if(allowed==null||codes==null||codes.isEmpty()||codes.size()>16)throw denied();
        var seen=new HashSet<String>();
        for(String code:codes)
            if(code==null||!allowed.contains(code)||!seen.add(code))throw denied();
    }
    private static ResponseStatusException denied(){
        return new ResponseStatusException(HttpStatus.FORBIDDEN,"ORG_ACCESS_DENIED");
    }
}
