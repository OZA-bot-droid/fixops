package com.fixops.member.security;

import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class RosterContactMaskingTest {
    private static final String PHONE="01012345678";
    private final RosterCrypto crypto=new RosterCrypto(key(1),key(2));
    private static String key(int value){byte[] bytes=new byte[32];Arrays.fill(bytes,(byte)value);return Base64.getEncoder().encodeToString(bytes);}
    @Test void masksOnlyLastFour(){assertEquals("***-****-5678",crypto.maskedContact(10,crypto.encrypt(10,PHONE),crypto.lookup(10,PHONE)));}
    @Test void supportsTenDigitMobile(){String p="0111234567";assertEquals("***-****-4567",crypto.maskedContact(10,crypto.encrypt(10,p),crypto.lookup(10,p)));}
    @Test void wrongRosterFailsClosed(){assertThrows(ResponseStatusException.class,()->crypto.maskedContact(11,crypto.encrypt(10,PHONE),crypto.lookup(11,PHONE)));}
    @Test void wrongLookupFailsClosed(){assertThrows(ResponseStatusException.class,()->crypto.maskedContact(10,crypto.encrypt(10,PHONE),crypto.lookup(10,"01012345679")));}
    @Test void tamperedCiphertextFailsClosed(){String[] parts=crypto.encrypt(10,PHONE).split(":");byte[] bytes=Base64.getDecoder().decode(parts[2]);bytes[0]^=1;String bad=parts[0]+":"+parts[1]+":"+Base64.getEncoder().encodeToString(bytes);assertEquals(503,assertThrows(ResponseStatusException.class,()->crypto.maskedContact(10,bad,crypto.lookup(10,PHONE))).getStatusCode().value());}
    @Test void unconfiguredKeysFailClosed(){assertThrows(ResponseStatusException.class,()->new RosterCrypto("","").maskedContact(10,"invalid","invalid"));}
}
