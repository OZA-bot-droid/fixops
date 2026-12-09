package com.fixops.member.security;

import com.fixops.member.service.AuthSessionCache;
import com.fixops.member.service.HouseholdAuthorizationService;
import com.fixops.member.service.AssetUnitClient;
import com.fixops.member.web.InternalAuthorizationController;
import com.fixops.member.web.Errors;
import org.junit.jupiter.api.*;
import org.springframework.context.annotation.*;
import org.springframework.core.env.MapPropertySource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockServletContext;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import java.nio.file.*;
import java.security.*;
import java.security.interfaces.*;
import java.time.Instant;
import java.util.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class InternalAuthorizationHttpTest {
    private static final String KEY="w".repeat(48), ASSET="a".repeat(48), AI="z".repeat(48);
    private static final UUID SID=UUID.fromString("83ec5e2a-703b-42f1-930f-855ef21dabc1");
    private static final String AUDIT="/internal/authorization/workorder-operation/check";
    private static final String BOOKING="/internal/authorization/booking-operation/check";
    private AnnotationConfigWebApplicationContext context;
    private MockMvc mvc;
    private JdbcTemplate db;
    private AuthSessionCache sessions;
    private JwtEncoder encoder;
    @org.junit.jupiter.api.io.TempDir Path keys;

    @Configuration(proxyBeanMethods=false)
    @EnableWebMvc
    @EnableWebSecurity
    @Import({MemberSecurityConfig.class, InternalAuthorizationController.class, Errors.class})
    static class Fixture {
        @Bean JdbcTemplate db(){return mock(JdbcTemplate.class);}
        @Bean AuthSessionCache sessions(){return mock(AuthSessionCache.class);}
        @Bean HouseholdAuthorizationService households(){return mock(HouseholdAuthorizationService.class);}
        @Bean AssetUnitClient assetUnits(){return mock(AssetUnitClient.class);}
    }
    private static KeyPair pair() throws Exception {
        var g=KeyPairGenerator.getInstance("RSA");g.initialize(2048);return g.generateKeyPair();
    }
    @BeforeEach void start() throws Exception {
        var pair=pair();
        var priv=keys.resolve("private.pem");var pub=keys.resolve("public.pem");
        Files.writeString(priv,Base64.getEncoder().encodeToString(pair.getPrivate().getEncoded()));
        Files.writeString(pub,Base64.getEncoder().encodeToString(pair.getPublic().getEncoded()));
        context=new AnnotationConfigWebApplicationContext();
        context.setServletContext(new MockServletContext());
        context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("fixture",Map.of(
            "fixops.jwt.private-key-path",priv.toString(),"fixops.jwt.public-key-path",pub.toString(),
            "fixops.jwt.issuer","fixops-test","fixops.jwt.audience","fixops-api",
            "fixops.cookie.allowed-origins","http://localhost:5173",
            "fixops.internal.workorder-authz-key",KEY,"fixops.internal.asset-authz-key",ASSET,
            "fixops.internal.inventory-authz-key","i".repeat(48),"fixops.internal.ai-authz-key",AI)));
        context.register(Fixture.class);context.refresh();
        mvc=MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        db=context.getBean(JdbcTemplate.class);sessions=context.getBean(AuthSessionCache.class);
        encoder=context.getBean(JwtEncoder.class);
        when(sessions.isActive(SID,5L)).thenReturn(true);
        // Context/MockMvc initialization may inspect mock beans. Keep stubs, but
        // start HTTP interaction accounting only after the fixture is ready.
        clearInvocations(db, sessions);
    }
    @AfterEach void stop(){if(context!=null)context.close();}
    private String token(JwtEncoder signer,String issuer,String audience,Instant issued,Instant expires){
        var claims=JwtClaimsSet.builder().issuer(issuer).subject("5").audience(List.of(audience))
            .issuedAt(issued).expiresAt(expires).claim("sid",SID.toString()).claim("account_type","PERSONAL").build();
        return signer.encode(JwtEncoderParameters.from(JwsHeader.with(SignatureAlgorithm.RS256).keyId("fixops-key-1").build(),claims)).getTokenValue();
    }
    private String valid(){var now=Instant.now();return token(encoder,"fixops-test","fixops-api",now.minusSeconds(5),now.plusSeconds(300));}
    private MockHttpServletRequestBuilder request(String path,String operation,String jwt,String service,String key){
        var req=post(path).contentType("application/json").content("{\"organizationId\":20,\"complexId\":30,\"operation\":\""+operation+"\""+(BOOKING.equals(path)?",\"locationId\":40":"")+"}");
        if(jwt!=null)req.header("Authorization","Bearer "+jwt);
        if(service!=null)req.header("X-FixOps-Service",service);
        if(key!=null)req.header("X-FixOps-Service-Key",key);
        return req;
    }
    @Test void missingAndInvalidJwtNeverReachDatabase() throws Exception {
        var wrong=pair();var wrongEncoder=new MemberSecurityConfig().jwtEncoder((RSAPrivateKey)wrong.getPrivate(),(RSAPublicKey)wrong.getPublic());
        var now=Instant.now();
        for(String jwt:new String[]{null,"not-a-jwt",token(wrongEncoder,"fixops-test","fixops-api",now.minusSeconds(10),now.plusSeconds(300)),
                token(encoder,"fixops-test","fixops-api",now.minusSeconds(600),now.minusSeconds(300)),
                token(encoder,"wrong-issuer","fixops-api",now.minusSeconds(10),now.plusSeconds(300)),
                token(encoder,"fixops-test","wrong-audience",now.minusSeconds(10),now.plusSeconds(300))}){
            mvc.perform(request(AUDIT,"STATISTICS_AUDIT_READ",jwt,"workorder",KEY)).andExpect(status().isUnauthorized());
            mvc.perform(request(BOOKING,"BOOKING_APPROVE",jwt,"workorder",KEY)).andExpect(status().isUnauthorized());
        }
        verifyNoInteractions(db,sessions);
    }
    @Test void revokedSessionAndForgedServiceCredentialsFailClosed() throws Exception {
        String jwt=valid();when(sessions.isActive(SID,5L)).thenReturn(false);
        mvc.perform(request(AUDIT,"STATISTICS_AUDIT_READ",jwt,"workorder",KEY)).andExpect(status().isUnauthorized());
        mvc.perform(request(BOOKING,"BOOKING_APPROVE",jwt,"workorder",KEY)).andExpect(status().isUnauthorized());
        verify(sessions,times(2)).isActive(SID,5L);
        verifyNoInteractions(db);
        when(sessions.isActive(SID,5L)).thenReturn(true);
        // Separate the revoked-session and forged-credential request phases.
        // Do not clear DB interactions: a forbidden DB access must still fail.
        clearInvocations(sessions);
        for(String key:new String[]{null,""," ",KEY.substring(1),ASSET,AI}){
            mvc.perform(request(AUDIT,"STATISTICS_AUDIT_READ",jwt,"workorder",key)).andExpect(status().isForbidden());
            mvc.perform(request(BOOKING,"BOOKING_APPROVE",jwt,"workorder",key)).andExpect(status().isForbidden());
        }
        mvc.perform(request(AUDIT,"STATISTICS_AUDIT_READ",jwt,"ai",AI)).andExpect(status().isForbidden());
        mvc.perform(request(BOOKING,"BOOKING_APPROVE",jwt,"asset",ASSET)).andExpect(status().isForbidden());
        verify(sessions,times(14)).isActive(SID,5L);
        verifyNoInteractions(db);
    }
    @Test void ownerAuditPositiveControlAndLiveGrantRevocation() throws Exception {
        when(db.queryForList(contains("with requested as"),eq("STATISTICS_READ"),eq(30L),eq(20L),eq(5L)))
            .thenReturn(List.of(Map.of("membership_id",6L,"kind","BUILDING","is_owner",true)),List.of());
        String jwt=valid();
        mvc.perform(request(AUDIT,"STATISTICS_AUDIT_READ",jwt,"workorder",KEY)).andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"));
        mvc.perform(request(AUDIT,"STATISTICS_AUDIT_READ",jwt,"workorder",KEY)).andExpect(status().isForbidden());
    }
    @Test void bookingApprovalMissingGrantDeniedAtHttpBoundary() throws Exception {
        when(db.queryForList(contains("om.role='TECHNICIAN'"),eq(20L),eq(5L),eq(true),eq(true),eq(30L),eq(30L))).thenReturn(List.of());
        when(db.queryForList(contains("with requested as"),eq("BOOKING_APPROVE"),eq(30L),eq(20L),eq(5L))).thenReturn(List.of());
        mvc.perform(request(BOOKING,"BOOKING_APPROVE",valid(),"workorder",KEY)).andExpect(status().isForbidden());
        verify(db).queryForList(contains("with requested as"),eq("BOOKING_APPROVE"),eq(30L),eq(20L),eq(5L));
    }
}
