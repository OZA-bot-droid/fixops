package com.fixops.member.security;
import java.util.Base64;
import java.util.Arrays;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
class HouseholdProfileMaskingTest {
    private RosterCrypto crypto(){byte[] a=new byte[32],b=new byte[32];Arrays.fill(b,(byte)1);return new RosterCrypto(Base64.getEncoder().encodeToString(a),Base64.getEncoder().encodeToString(b));}
    @Test void masksNameAndContact(){var c=crypto();assertEquals("***",c.maskedProfile(4,2,"name",c.encryptProfile(4,2,"name","김")));assertEquals("***-****-1234",c.maskedProfile(4,2,"contact",c.encryptProfile(4,2,"contact","01012341234")));}
    @Test void refusesOtherContexts(){var c=crypto();String v=c.encryptProfile(4,2,"name","Fixture");assertThrows(ResponseStatusException.class,()->c.maskedProfile(5,2,"name",v));assertThrows(ResponseStatusException.class,()->c.maskedProfile(4,3,"name",v));assertThrows(ResponseStatusException.class,()->c.maskedProfile(4,2,"contact",v));}
    @Test void rejectsInvalidCiphertext(){var c=crypto();assertThrows(ResponseStatusException.class,()->c.maskedProfile(4,2,"name","v1:invalid:invalid"));assertNull(c.maskedProfile(4,2,"name",null));}
}
