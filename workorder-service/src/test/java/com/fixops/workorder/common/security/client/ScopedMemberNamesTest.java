package com.fixops.workorder.common.security.client;

import com.fixops.workorder.common.response.BusinessException;
import com.fixops.workorder.common.response.ErrorCode;
import com.fixops.workorder.common.security.client.MemberAuthorizationClient.MemberNameContext;
import com.fixops.workorder.common.security.client.ScopedMemberNames.Scope;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.stream.LongStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ScopedMemberNamesTest {
    private static final String BEARER = "Bearer test-token";

    @Test
    void groupsByExactScopeAndDeduplicatesIds() {
        var client = mock(MemberAuthorizationClient.class);
        var names = new ScopedMemberNames();
        var a = new Scope(1L, 2L, 3L);
        var b = new Scope(1L, 2L, 4L);
        names.add(a, 10L, 11L, null);
        names.add(a, 10L);
        names.add(b, 10L);
        when(client.getMemberNames(BEARER, 1L, 2L, 3L, MemberNameContext.WORKORDER, 10L, 11L))
                .thenReturn(Map.of(10L, "등록자", 11L, "담당 기술자"));
        when(client.getMemberNames(BEARER, 1L, 2L, 4L, MemberNameContext.WORKORDER, 10L))
                .thenReturn(Map.of());
        names.resolve(client, BEARER, MemberNameContext.WORKORDER);
        assertEquals("등록자", names.get(a, 10L));
        assertEquals("담당 기술자", names.get(a, 11L));
        assertNull(names.get(b, 10L));
        assertNull(names.get(a, null));
        verify(client).getMemberNames(BEARER, 1L, 2L, 3L, MemberNameContext.WORKORDER, 10L, 11L);
        verify(client).getMemberNames(BEARER, 1L, 2L, 4L, MemberNameContext.WORKORDER, 10L);
        verifyNoMoreInteractions(client);
    }

    @Test
    void chunksRequestsAtFiftyAndDoesNotExposeDeniedScope() {
        var client = mock(MemberAuthorizationClient.class);
        var names = new ScopedMemberNames();
        var scope = new Scope(1L, null, 3L);
        Long[] first = LongStream.rangeClosed(1, 50).boxed().toArray(Long[]::new);
        names.add(scope, LongStream.rangeClosed(1, 51).boxed().toArray(Long[]::new));
        when(client.getMemberNames(BEARER, 1L, null, 3L, MemberNameContext.BOOKING, first))
                .thenReturn(Map.of(1L, "이름"));
        when(client.getMemberNames(BEARER, 1L, null, 3L, MemberNameContext.BOOKING, 51L))
                .thenThrow(new BusinessException(ErrorCode.ORG_ACCESS_DENIED));
        names.resolve(client, BEARER, MemberNameContext.BOOKING);
        assertNull(names.get(scope, 1L));
        assertNull(names.get(scope, 51L));
        verify(client).getMemberNames(BEARER, 1L, null, 3L, MemberNameContext.BOOKING, first);
        verify(client).getMemberNames(BEARER, 1L, null, 3L, MemberNameContext.BOOKING, 51L);
    }

    @Test
    void authenticationFailureIsNotHidden() {
        var client = mock(MemberAuthorizationClient.class);
        var names = new ScopedMemberNames();
        var scope = new Scope(1L, 2L, 3L);
        names.add(scope, 10L);
        when(client.getMemberNames(BEARER, 1L, 2L, 3L, MemberNameContext.REPORT_OWNER, 10L))
                .thenThrow(new BusinessException(ErrorCode.UNAUTHENTICATED));
        assertThrows(BusinessException.class,
                () -> names.resolve(client, BEARER, MemberNameContext.REPORT_OWNER));
    }
}
