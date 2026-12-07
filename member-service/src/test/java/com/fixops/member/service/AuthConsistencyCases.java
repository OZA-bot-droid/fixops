package com.fixops.member.service;

import java.util.*;
import static com.fixops.member.service.AuthConsistencyInspector.*;

/** No external test dependency; also runnable using javac/java. */
final class AuthConsistencyCases {
    private static final String SID = "00000000-0000-0000-0000-000000000001";
    private static final String OTHER = "00000000-0000-0000-0000-000000000002";
    private static Session session(boolean revoked, boolean stamp, long age, long remaining, long active, long unrevoked, long wrong, long overlong) {
        return new Session(SID, 12L, revoked, stamp, age, remaining, active, unrevoked, wrong, overlong);
    }
    private static Session active() { return session(false,false,120000,600000,1,1,0,0); }
    private static RedisEntry key(String sid, String owner, long ttl, boolean wrongType) { return new RedisEntry(sid,owner,ttl,wrongType); }
    private static RedisEntry good() { return key(SID,"12",600000,false); }
    private static Set<Finding> inspectOne(Session s, RedisEntry r) {
        return inspect(s==null?Map.of():Map.of(s.sid(),s),r==null?Map.of():Map.of(r.keySuffix(),r),60000,10000);
    }
    private static void expect(Set<Finding> f, String... codes) {
        Set<String> actual = new HashSet<>(); for (Finding x:f) actual.add(x.code());
        if (!actual.equals(Set.of(codes))) throw new AssertionError("expected="+Set.of(codes)+" actual="+actual);
    }
    static Map<String,Runnable> cases() {
        Map<String,Runnable> m=new LinkedHashMap<>();
        m.put("active clean",()->expect(inspectOne(active(),good())));
        m.put("revoked clean",()->expect(inspectOne(session(true,true,120000,600000,0,0,0,0),null)));
        m.put("expired clean",()->expect(inspectOne(session(false,false,120000,-1000,0,1,0,0),null)));
        m.put("new session grace",()->expect(inspectOne(session(false,false,1000,600000,1,1,0,0),null)));
        m.put("missing key",()->expect(inspectOne(active(),null),"ACTIVE_REDIS_MISSING"));
        m.put("near expiry grace",()->expect(inspectOne(session(false,false,120000,1000,1,1,0,0),null)));
        m.put("revoked Redis active",()->expect(inspectOne(session(true,true,120000,600000,0,0,0,0),good()),"REVOKED_REDIS_ACTIVE"));
        m.put("expired Redis active",()->expect(inspectOne(session(false,false,120000,-30000,0,1,0,0),key(SID,"12",5000,false)),"EXPIRED_REDIS_ACTIVE","TTL_MISMATCH"));
        m.put("orphan",()->expect(inspectOne(null,key(OTHER,"12",600000,false)),"REDIS_ORPHAN"));
        m.put("wrong owner",()->expect(inspectOne(active(),key(SID,"13",600000,false)),"REDIS_OWNER_MISMATCH"));
        m.put("wrong type",()->expect(inspectOne(active(),key(SID,null,600000,true)),"REDIS_WRONG_TYPE"));
        m.put("malformed key",()->expect(inspectOne(null,key("1-1-1-1-1","12",600000,false)),"MALFORMED_REDIS_KEY"));
        m.put("no TTL",()->expect(inspectOne(active(),key(SID,"12",-1,false)),"REDIS_NO_EXPIRY"));
        m.put("TTL mismatch",()->expect(inspectOne(active(),key(SID,"12",400000,false)),"TTL_MISMATCH"));
        m.put("TTL tolerance",()->expect(inspectOne(active(),key(SID,"12",595000,false))));
        m.put("multiple refresh tokens",()->expect(inspectOne(session(false,false,120000,600000,2,2,0,0),good()),"ACTIVE_TOKEN_COUNT"));
        m.put("revoked token remains",()->expect(inspectOne(session(true,true,120000,600000,0,1,0,0),null),"REVOKED_TOKEN_NOT_REVOKED"));
        m.put("expired session active token",()->expect(inspectOne(session(false,false,120000,-30000,1,1,0,1),null),"EXPIRED_SESSION_ACTIVE_TOKEN","TOKEN_EXPIRY_EXCEEDS_SESSION"));
        m.put("token ownership",()->expect(inspectOne(session(false,false,120000,600000,1,1,1,0),good()),"TOKEN_OWNER_MISMATCH"));
        m.put("revoked timestamp",()->expect(inspectOne(session(true,false,120000,600000,0,0,0,0),null),"REVOKED_TIMESTAMP_MISMATCH"));
        return m;
    }
    public static void main(String[] args) {
        cases().forEach((name, test)->{test.run(); System.out.println("PASS "+name);});
        System.out.println(cases().size()+" independent checks passed");
    }
}
