package com.fixops.member.notification;

import java.util.*;

/** Bounded, process-local one-shot wait registry; callbacks run outside the monitor. */
public final class NotificationWaitRegistry {
    private final Map<Long, Set<Registration>> waiting = new HashMap<>();
    private final int maxTotal, maxPerMember;
    private int count;
    public NotificationWaitRegistry(int maxTotal, int maxPerMember) {
        if (maxTotal < 1 || maxPerMember < 1) throw new IllegalArgumentException();
        this.maxTotal=maxTotal; this.maxPerMember=maxPerMember;
    }
    public final class Registration implements AutoCloseable {
        private final long member;
        private final Runnable callback;
        private Registration(long member, Runnable callback) { this.member=member; this.callback=callback; }
        @Override public void close() { remove(this); }
    }
    public synchronized Registration register(long member, Runnable callback) {
        if (member <= 0) throw new IllegalArgumentException();
        Objects.requireNonNull(callback);
        var current=waiting.get(member);
        if (count>=maxTotal || (current!=null && current.size()>=maxPerMember)) return null;
        var registration=new Registration(member,callback);
        waiting.computeIfAbsent(member, ignored->new LinkedHashSet<>()).add(registration);
        count++;
        return registration;
    }
    private synchronized void remove(Registration registration) {
        var group=waiting.get(registration.member);
        if (group!=null && group.remove(registration)) {
            count--; if(group.isEmpty()) waiting.remove(registration.member);
        }
    }
    public void signal(long member) {
        List<Registration> targets;
        synchronized(this) {
            var group=waiting.remove(member);
            if(group==null)return;
            count-=group.size(); targets=List.copyOf(group);
        }
        for(var target:targets) {
            try { target.callback.run(); } catch(RuntimeException ignored) { /* isolate waiters */ }
        }
    }
    public synchronized int size(){return count;}
}
