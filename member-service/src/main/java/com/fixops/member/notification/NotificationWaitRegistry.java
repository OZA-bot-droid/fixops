package com.fixops.member.notification;

import java.util.*;

/** Bounded, process-local one-shot wait registry; callbacks run outside the monitor. */
public final class NotificationWaitRegistry {
    private final Map<Key, Set<Registration>> waiting = new HashMap<>();
    private final int maxTotal, maxPerMember;
    private int count;
    private record Key(long member,Long version) {
        Key { if(member<=0||(version!=null&&version<=0))throw new IllegalArgumentException(); }
    }
    public NotificationWaitRegistry(int maxTotal, int maxPerMember) {
        if (maxTotal < 1 || maxPerMember < 1) throw new IllegalArgumentException();
        this.maxTotal=maxTotal; this.maxPerMember=maxPerMember;
    }
    public final class Registration implements AutoCloseable {
        private final Key member;
        private final Runnable callback;
        private Registration(Key member, Runnable callback) { this.member=member; this.callback=callback; }
        @Override public void close() { remove(this); }
    }
    public Registration register(long member,Runnable callback){return register(member,null,callback);}
    public synchronized Registration register(long member,Long version,Runnable callback) {
        Key key=new Key(member,version);
        Objects.requireNonNull(callback);
        int memberCount=waiting.entrySet().stream().filter(e->e.getKey().member()==member).mapToInt(e->e.getValue().size()).sum();
        if (count>=maxTotal || memberCount>=maxPerMember) return null;
        var registration=new Registration(key,callback);
        waiting.computeIfAbsent(key, ignored->new LinkedHashSet<>()).add(registration);
        count++;
        return registration;
    }
    private synchronized void remove(Registration registration) {
        var group=waiting.get(registration.member);
        if (group!=null && group.remove(registration)) {
            count--; if(group.isEmpty()) waiting.remove(registration.member);
        }
    }
    public void signal(long member){signal(member,null);}
    public void signal(long member,Long version) {
        Key key=new Key(member,version);
        List<Registration> targets;
        synchronized(this) {
            var group=waiting.remove(key);
            if(group==null)return;
            count-=group.size(); targets=List.copyOf(group);
        }
        for(var target:targets) {
            try { target.callback.run(); } catch(RuntimeException ignored) { /* isolate waiters */ }
        }
    }
    public synchronized int size(){return count;}
}
