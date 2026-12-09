package com.fixops.member.security;

import org.junit.jupiter.api.Test;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class HouseholdProfileCryptoTest {
    final byte[] key=new byte[32];
    RosterCrypto crypto(){byte[] lookup=new byte[32];Arrays.fill(lookup,(byte)1);return new RosterCrypto(Base64.getEncoder().encodeToString(key),Base64.getEncoder().encodeToString(lookup));}
    String decrypt(String value,String aad)throws Exception{
        var p=value.split(":");var cipher=Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE,new SecretKeySpec(key,"AES"),new GCMParameterSpec(128,Base64.getDecoder().decode(p[1])));
        cipher.updateAAD(aad.getBytes(StandardCharsets.UTF_8));return new String(cipher.doFinal(Base64.getDecoder().decode(p[2])),StandardCharsets.UTF_8);
    }
    @Test void encryptsAndBindsToMemberVersionAndField()throws Exception{
        var c=crypto();String value=c.encryptProfile(4,1,"name","Fixture");
        assertEquals("Fixture",decrypt(value,"household-profile:4:1:name"));
        assertThrows(javax.crypto.AEADBadTagException.class,()->decrypt(value,"household-profile:4:2:name"));
        assertThrows(javax.crypto.AEADBadTagException.class,()->decrypt(value,"household-profile:5:1:name"));
        assertThrows(javax.crypto.AEADBadTagException.class,()->decrypt(value,"household-profile:4:1:contact"));
        assertNotEquals(value,c.encryptProfile(4,1,"name","Fixture"));
    }
    @Test void originalRosterCipherStillVerifies(){var c=crypto();String phone="01012345678",value=c.encrypt(7,phone),hmac=c.lookup(7,phone);assertEquals(phone,c.verifiedContact(7,value,hmac));assertEquals("***-****-5678",c.maskedContact(7,value,hmac));}
}
