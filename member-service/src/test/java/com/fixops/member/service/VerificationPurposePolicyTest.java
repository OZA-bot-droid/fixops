package com.fixops.member.service;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class VerificationPurposePolicyTest {
    @Test void removedPurposeCannotIssueOrConsume(){
        var db=mock(JdbcTemplate.class);
        var delivery=mock(VerificationDelivery.class);
        var service=new VerificationService(db,delivery,"");
        assertEquals(400,assertThrows(ResponseStatusException.class,()->service.issue(1L,"RESIDENT","01012345678")).getStatusCode().value());
        assertEquals(400,assertThrows(ResponseStatusException.class,()->service.consume(1L,"RESIDENT",UUID.randomUUID(),"123456","01012345678")).getStatusCode().value());
        verifyNoInteractions(db,delivery);
    }
}
