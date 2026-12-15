package com.fixops.member.service;

import java.util.Locale;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/** Distinct login namespaces; existing email API remains compatible. */
public record LoginIdentifier(String value, boolean household) {
    private static final Pattern HOUSEHOLD=Pattern.compile("hh-[a-z0-9][a-z0-9-]{2,95}");
    public static LoginIdentifier parse(String email,String loginId){
        if((email==null)==(loginId==null))throw invalid();
        if(loginId!=null){
            String normalized=loginId.strip().toLowerCase(Locale.ROOT);
            if(HOUSEHOLD.matcher(normalized).matches())return new LoginIdentifier(normalized,true);
            return new LoginIdentifier(personalId(normalized),false);
        }
        String normalized=email.strip().toLowerCase(Locale.ROOT);
        if(normalized.isEmpty()||normalized.length()>255||!normalized.contains("@"))throw invalid();
        return new LoginIdentifier(normalized,false);
    }
    public static String personalId(String raw){
        if(raw==null)throw invalid();
        String normalized=raw.strip().toLowerCase(Locale.ROOT);
        if(normalized.startsWith("hh-")||!normalized.matches("[a-z0-9][a-z0-9_-]{3,29}"))throw invalid();
        return normalized;
    }
    private static ResponseStatusException invalid(){return new ResponseStatusException(HttpStatus.BAD_REQUEST,"INVALID_INPUT");}
}
