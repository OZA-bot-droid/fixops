package com.fixops.member.service;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

class LoginIdentifierTest {
    @Test void personalEmailNamespace(){
        var id=LoginIdentifier.parse("User@Example.com",null);
        assertEquals("user@example.com",id.value());
        assertFalse(id.household());
    }
    @Test void householdNamespace(){
        var id=LoginIdentifier.parse(null,"HH-3-12-1501");
        assertEquals("hh-3-12-1501",id.value());
        assertTrue(id.household());
    }
    @Test void personalLoginIdNamespace(){
        var id=LoginIdentifier.parse(null,"Manager_01");
        assertEquals("manager_01",id.value());assertFalse(id.household());
        assertThrows(ResponseStatusException.class,()->LoginIdentifier.personalId("hh-1-2-3"));
        assertThrows(ResponseStatusException.class,()->LoginIdentifier.personalId("abc"));
        assertThrows(ResponseStatusException.class,()->LoginIdentifier.personalId("a@b.com"));
    }
    @Test void ambiguousOrMalformedIdentifiersAreDenied(){
        assertThrows(ResponseStatusException.class,()->LoginIdentifier.parse("a@b.com","hh-3-12-1501"));
        assertThrows(ResponseStatusException.class,()->LoginIdentifier.parse(null,null));
        assertThrows(ResponseStatusException.class,()->LoginIdentifier.parse(null,"a@b.com"));
        assertThrows(ResponseStatusException.class,()->LoginIdentifier.parse("hh-3-12-1501",null));
    }
}
