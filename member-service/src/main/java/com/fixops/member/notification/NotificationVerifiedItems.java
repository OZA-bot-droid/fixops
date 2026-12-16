package com.fixops.member.notification;

import java.util.AbstractSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/** Request-local optional display metadata. Set identity remains exactly the
 * previously verified Item identity; no cache and no authorization by name. */
final class NotificationVerifiedItems<T> extends AbstractSet<T> {
    private final Set<T> verified;
    private final Map<T,String> names;
    private NotificationVerifiedItems(Set<T> verified, Map<T,String> names) {
        this.verified=Set.copyOf(verified); this.names=Map.copyOf(names);
    }
    static <T> Set<T> of(Set<T> verified, Map<String,String> resourceNames, Function<T,Long> id) {
        if(resourceNames==null||resourceNames.isEmpty())return Set.copyOf(verified);
        var names=new LinkedHashMap<T,String>();
        for(T item:verified){
            String name=clean(resourceNames.get(Long.toString(id.apply(item))));
            if(name!=null)names.put(item,name);
        }
        return new NotificationVerifiedItems<>(verified,names);
    }
    static String nameFor(Set<?> verified,Object item) {
        return verified instanceof NotificationVerifiedItems<?> named && verified.contains(item)
            ? named.names.get(item) : null;
    }
    static String clean(String raw){
        if(raw==null||raw.length()>500||raw.isBlank()||raw.chars().anyMatch(Character::isISOControl))return null;
        return raw.strip();
    }
    @Override public Iterator<T> iterator(){return verified.iterator();}
    @Override public int size(){return verified.size();}
    @Override public boolean contains(Object item){return verified.contains(item);}
}
