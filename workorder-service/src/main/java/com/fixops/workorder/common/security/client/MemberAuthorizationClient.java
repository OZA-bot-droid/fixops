package com.fixops.workorder.common.security.client;

import com.fixops.workorder.common.response.BusinessException;
import com.fixops.workorder.common.response.ErrorCode;

import com.fixops.workorder.common.security.dto.AuthorizationDecision;
import com.fixops.workorder.common.security.dto.AuthorizationResponse;
import com.fixops.workorder.common.security.dto.AuthorizationScope;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;

import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Objects;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.HashMap;

@Component
public class MemberAuthorizationClient {

    private final RestClient client;

    private final String key;

    // 회원 이름 조회 목적
    public enum MemberNameContext {
        // 개인 세대 신고 상세, 방문 예약
        REPORT_OWNER,

        // 관리자·기술자 신고 상세
        REPORT_STAFF,

        // 예약 상세
        BOOKING,

        WORKORDER,
        STATISTICS,
        STATISTICS_AUDIT
    }

    // 회원 이름 조회 요청
    public record MemberNamesScope(Long organizationId, Long complexId, Long locationId, MemberNameContext context, List<Long> memberIds) {
    }

    // 회원 이름 조회 결과
    public record MemberNameData(Long memberId, String displayName) {
    }


    // Member Service API 응답
    public record MemberNamesResponse(Boolean success, List<MemberNameData> data) {
    }

    public MemberAuthorizationClient(@Value("${fixops.member.url:http://127.0.0.1:8081}") String url,
                                     @Value("${fixops.internal.workorder-authz-key:}") String key) {

        this.key = key;

        var factory = new JdkClientHttpRequestFactory(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).followRedirects(
                                                        HttpClient.Redirect.NEVER).build());

        factory.setReadTimeout(Duration.ofSeconds(3));

        this.client = RestClient.builder().baseUrl(url).requestFactory(factory)
                .defaultStatusHandler(status -> !status.is2xxSuccessful() && !status.isError(), (request, response) -> {
                    throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE);
                }).build();
    }


    // Member 서비스 인증 및 인가 검증
    public AuthorizationDecision check(String bearer, AuthorizationScope scope) {

        // 1. Authorization 헤더 검증
        if (bearer == null || !bearer.startsWith("Bearer ") || bearer.substring(7).isBlank()) {

            throw new BusinessException(ErrorCode.UNAUTHENTICATED);
        }


        // 2. 요청 범위 확인
        validateScope(scope);


        // 3. 내부 서비스 인증키 확인
        if (key == null || key.length() < 43) {

            throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE);
        }


        AuthorizationResponse response;

        try {

            // 4. Member 내부 권한 검증 API 호출
            response = client.post()
                    .uri("/internal/authorization/check")
                    .header("Authorization", bearer)
                    .header("X-FixOps-Service", "workorder")
                    .header("X-FixOps-Service-Key", key)
                    .body(scope)
                    .retrieve()
                    .body(AuthorizationResponse.class);

        } catch (RestClientResponseException ex) {

            int status = ex.getStatusCode().value();

            if (status == 401) {

                throw new BusinessException(ErrorCode.UNAUTHENTICATED);
            }

            if (status == 403) {

                throw new BusinessException(ErrorCode.ORG_ACCESS_DENIED);
            }

            throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE);

        } catch (RestClientException ex) {

            throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE);
        }


        // 5. Member 응답 유효성 검증
        if (response == null || !Boolean.TRUE.equals(response.success()) || response.data() == null) {

            throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE);
        }


        AuthorizationDecision decision = response.data();


        // 6. 검증 결과 확인
        if (!Boolean.TRUE.equals(decision.allowed())
                || decision.memberId() == null
                || decision.memberId() <= 0
                || decision.membershipId() == null
                || decision.membershipId() <= 0
                || !Objects.equals(scope.organizationId(), decision.organizationId())
                || decision.role() == null || !decision.matchesResource(scope)) {

            throw new BusinessException(ErrorCode.ORG_ACCESS_DENIED);
        }


        // 7. 검증된 사용자 정보 반환
        return decision;
    }


    // 조직 및 단지·장소 ID 유효성 검증
    private void validateScope(AuthorizationScope scope) {

        if (scope == null || scope.organizationId() == null || scope.organizationId() <= 0) {

            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }

        validateOptionalId(scope.complexId());

        validateOptionalId(scope.locationId());
    }


    private void validateOptionalId(Long id) {

        if (id != null && id <= 0) {

            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }
    }

    public record ReportOperationScope(Long organizationId,Long complexId,String operation){}
    public record ReportOperationDecision(Long memberId,Long membershipId,Long organizationId,Long complexId,
        String organizationKind,com.fixops.workorder.common.security.domain.MemberRole role,Boolean allowed,
        String accountType,String adminKind,String operation){}
    public record ReportOperationResponse(Boolean success,ReportOperationDecision data){}

    public AuthorizationDecision checkReportOperation(String bearer,Long org,Long complex,String operation){
        if(bearer==null||!bearer.startsWith("Bearer ")||bearer.substring(7).isBlank())
            throw new BusinessException(ErrorCode.UNAUTHENTICATED);
        validateScope(new AuthorizationScope(org,complex,null));
        if(!"REPORT_READ".equals(operation)&&!"REPORT_MANAGE".equals(operation))
            throw new BusinessException(ErrorCode.INVALID_INPUT);
        if(key==null||key.length()<43)throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE);
        ReportOperationResponse response;
        try{
            response=client.post().uri("/internal/authorization/report-operation/check")
                .header("Authorization",bearer).header("X-FixOps-Service","workorder")
                .header("X-FixOps-Service-Key",key).body(new ReportOperationScope(org,complex,operation))
                .retrieve().body(ReportOperationResponse.class);
        }catch(RestClientResponseException ex){
            if(ex.getStatusCode().value()==401)throw new BusinessException(ErrorCode.UNAUTHENTICATED);
            if(ex.getStatusCode().value()==403)throw new BusinessException(ErrorCode.ORG_ACCESS_DENIED);
            throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE);
        }catch(RestClientException ex){throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE);}
        if(response==null||!Boolean.TRUE.equals(response.success())||response.data()==null)
            throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE);
        return validateReportOperation(response.data(),org,complex,operation);
    }

    static AuthorizationDecision validateReportOperation(ReportOperationDecision d,Long org,Long complex,String operation){
        if(d==null||!Boolean.TRUE.equals(d.allowed())||d.memberId()==null||d.memberId()<=0
            ||d.membershipId()==null||d.membershipId()<=0||!Objects.equals(org,d.organizationId())
            ||!Objects.equals(complex,d.complexId())||!Objects.equals(operation,d.operation())
            ||!"PERSONAL".equals(d.accountType())
            ||!("FACTORY".equals(d.organizationKind())&&complex==null||"BUILDING".equals(d.organizationKind())&&complex!=null))
            throw new BusinessException(ErrorCode.ORG_ACCESS_DENIED);
        boolean admin=d.role()==com.fixops.workorder.common.security.domain.MemberRole.ADMIN
            && ("OWNER".equals(d.adminKind())||"DELEGATED".equals(d.adminKind()));
        boolean tech=d.role()==com.fixops.workorder.common.security.domain.MemberRole.TECHNICIAN
            && d.adminKind()==null&&"REPORT_READ".equals(operation);
        if(!admin&&!tech||"STATISTICS_AUDIT_READ".equals(operation)&&(!admin||!"OWNER".equals(d.adminKind())))throw new BusinessException(ErrorCode.ORG_ACCESS_DENIED);
        return new AuthorizationDecision(d.memberId(),d.membershipId(),d.organizationId(),d.role(),true,"PERSONAL",null,complex,null);
    }

    public record WorkOrderOperationScope(Long organizationId,Long complexId,String operation){}
    public record WorkOrderOperationDecision(Long memberId,Long membershipId,Long organizationId,Long complexId,
        String organizationKind,com.fixops.workorder.common.security.domain.MemberRole role,Boolean allowed,
        String accountType,String adminKind,String operation){}
    public record WorkOrderOperationResponse(Boolean success,WorkOrderOperationDecision data){}

    public AuthorizationDecision checkWorkOrderOperation(String bearer,Long org,Long complex,String operation){
        if(bearer==null||!bearer.startsWith("Bearer ")||bearer.substring(7).isBlank())
            throw new BusinessException(ErrorCode.UNAUTHENTICATED);
        validateScope(new AuthorizationScope(org,complex,null));
        if(operation==null||!java.util.Set.of("WORKORDER_READ","WORKORDER_ADMIN_READ","WORKORDER_CREATE","WORKORDER_CREATE_FROM_REPORT","WORKORDER_START","WORKORDER_COMPLETE","WORKORDER_ADMIN_STATUS","STATISTICS_READ","STATISTICS_AUDIT_READ").contains(operation))
            throw new BusinessException(ErrorCode.INVALID_INPUT);
        if(key==null||key.length()<43)throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE);
        WorkOrderOperationResponse response;
        try{
            response=client.post().uri("/internal/authorization/workorder-operation/check")
                .header("Authorization",bearer).header("X-FixOps-Service","workorder")
                .header("X-FixOps-Service-Key",key).body(new WorkOrderOperationScope(org,complex,operation))
                .retrieve().body(WorkOrderOperationResponse.class);
        }catch(RestClientResponseException ex){
            if(ex.getStatusCode().value()==401)throw new BusinessException(ErrorCode.UNAUTHENTICATED);
            if(ex.getStatusCode().value()==403)throw new BusinessException(ErrorCode.ORG_ACCESS_DENIED);
            throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE);
        }catch(RestClientException ex){throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE);}
        if(response==null||!Boolean.TRUE.equals(response.success())||response.data()==null)
            throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE);
        return validateWorkOrderOperation(response.data(),org,complex,operation);
    }

    public AuthorizationDecision checkInventoryUsage(String bearer,Long org,Long complex){
        if(bearer==null||!bearer.startsWith("Bearer ")||bearer.substring(7).isBlank())
            throw new BusinessException(ErrorCode.UNAUTHENTICATED);
        final String operation="STOCK_USAGE_CHECK";
        validateScope(new AuthorizationScope(org,complex,null));
        if(key==null||key.length()<43)throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE);
        WorkOrderOperationResponse response;
        try{
            response=client.post().uri("/internal/authorization/inventory-operation/check")
                .header("Authorization",bearer).header("X-FixOps-Service","workorder")
                .header("X-FixOps-Service-Key",key).body(new WorkOrderOperationScope(org,complex,operation))
                .retrieve().body(WorkOrderOperationResponse.class);
        }catch(RestClientResponseException ex){
            if(ex.getStatusCode().value()==401)throw new BusinessException(ErrorCode.UNAUTHENTICATED);
            if(ex.getStatusCode().value()==403)throw new BusinessException(ErrorCode.ORG_ACCESS_DENIED);
            throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE);
        }catch(RestClientException ex){throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE);}
        if(response==null||!Boolean.TRUE.equals(response.success())||response.data()==null)
            throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE);
        return validateWorkOrderOperation(response.data(),org,complex,operation);
    }

    static AuthorizationDecision validateWorkOrderOperation(WorkOrderOperationDecision d,Long org,Long complex,String operation){
        if(operation==null||!java.util.Set.of("WORKORDER_READ","WORKORDER_ADMIN_READ","WORKORDER_CREATE","WORKORDER_CREATE_FROM_REPORT","WORKORDER_START","WORKORDER_COMPLETE","WORKORDER_ADMIN_STATUS","STOCK_USAGE_CHECK","STATISTICS_READ","STATISTICS_AUDIT_READ").contains(operation)
            ||d==null||!Boolean.TRUE.equals(d.allowed())||d.memberId()==null||d.memberId()<=0
            ||d.membershipId()==null||d.membershipId()<=0||!Objects.equals(org,d.organizationId())
            ||!Objects.equals(complex,d.complexId())||!Objects.equals(operation,d.operation())
            ||!"PERSONAL".equals(d.accountType())
            ||!("FACTORY".equals(d.organizationKind())&&complex==null||"BUILDING".equals(d.organizationKind())&&complex!=null))
            throw new BusinessException(ErrorCode.ORG_ACCESS_DENIED);
        boolean admin=d.role()==com.fixops.workorder.common.security.domain.MemberRole.ADMIN
            && ("OWNER".equals(d.adminKind())||"DELEGATED".equals(d.adminKind()));
        boolean tech=d.role()==com.fixops.workorder.common.security.domain.MemberRole.TECHNICIAN
            && d.adminKind()==null&&java.util.Set.of("WORKORDER_READ","WORKORDER_CREATE","WORKORDER_CREATE_FROM_REPORT","WORKORDER_START","WORKORDER_COMPLETE","STOCK_USAGE_CHECK").contains(operation);
        if(!admin&&!tech)throw new BusinessException(ErrorCode.ORG_ACCESS_DENIED);
        if("STATISTICS_AUDIT_READ".equals(operation)&&(!admin||!"OWNER".equals(d.adminKind())))
            throw new BusinessException(ErrorCode.ORG_ACCESS_DENIED);
        return new AuthorizationDecision(d.memberId(),d.membershipId(),d.organizationId(),d.role(),true,"PERSONAL",null,complex,null);
    }

    public record AssignmentScope(Long organizationId,Long complexId,Long technicianId){}
    public record AssignmentDecision(Boolean allowed,Long technicianId,Long organizationId,Long complexId){}
    public record AssignmentResponse(Boolean success,AssignmentDecision data){}

    public void requireAssignmentTarget(String bearer,Long organizationId,Long complexId,Long technicianId){
        if(bearer==null||!bearer.startsWith("Bearer ")||bearer.substring(7).isBlank())
            throw new BusinessException(ErrorCode.UNAUTHENTICATED);
        validateScope(new AuthorizationScope(organizationId,complexId,null));
        if(technicianId==null||technicianId<=0)throw new BusinessException(ErrorCode.INVALID_INPUT);
        if(key==null||key.length()<43)throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE);
        AssignmentResponse response;
        try{
            response=client.post().uri("/internal/authorization/assignment-target")
                .header("Authorization",bearer).header("X-FixOps-Service","workorder")
                .header("X-FixOps-Service-Key",key)
                .body(new AssignmentScope(organizationId,complexId,technicianId))
                .retrieve().body(AssignmentResponse.class);
        }catch(RestClientResponseException ex){
            if(ex.getStatusCode().value()==401)throw new BusinessException(ErrorCode.UNAUTHENTICATED);
            if(ex.getStatusCode().value()==403)throw new BusinessException(ErrorCode.ORG_ACCESS_DENIED);
            throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE);
        }catch(RestClientException ex){throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE);}
        if(response==null||!Boolean.TRUE.equals(response.success())||response.data()==null)
            throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE);
        var d=response.data();
        if(!Boolean.TRUE.equals(d.allowed())||!Objects.equals(technicianId,d.technicianId())
            ||!Objects.equals(organizationId,d.organizationId())||!Objects.equals(complexId,d.complexId()))
            throw new BusinessException(ErrorCode.ORG_ACCESS_DENIED);
    }

    public record AssignmentOperationDecision(Boolean allowed,Long memberId,Long membershipId,
        Long organizationId,Long complexId,String organizationKind,String role,String adminKind,
        String accountType,java.util.List<String> permissionCodes,Long technicianId){}
    public record AssignmentOperationResponse(Boolean success,AssignmentOperationDecision data){}

    public AuthorizationDecision checkAssignmentOperation(String bearer,Long org,Long complex,Long technicianId){
        if(bearer==null||!bearer.startsWith("Bearer ")||bearer.substring(7).isBlank())
            throw new BusinessException(ErrorCode.UNAUTHENTICATED);
        validateScope(new AuthorizationScope(org,complex,null));
        if(technicianId==null||technicianId<=0)throw new BusinessException(ErrorCode.INVALID_INPUT);
        if(key==null||key.length()<43)throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE);
        AssignmentOperationResponse response;
        try{
            response=client.post().uri("/internal/authorization/assignment-operation/check")
                .header("Authorization",bearer).header("X-FixOps-Service","workorder")
                .header("X-FixOps-Service-Key",key).body(new AssignmentScope(org,complex,technicianId))
                .retrieve().body(AssignmentOperationResponse.class);
        }catch(RestClientResponseException ex){
            if(ex.getStatusCode().value()==401)throw new BusinessException(ErrorCode.UNAUTHENTICATED);
            if(ex.getStatusCode().value()==403)throw new BusinessException(ErrorCode.ORG_ACCESS_DENIED);
            throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE);
        }catch(RestClientException ex){throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE);}
        if(response==null||!Boolean.TRUE.equals(response.success())||response.data()==null)
            throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE);
        return validateAssignmentOperation(response.data(),org,complex,technicianId);
    }

    static AuthorizationDecision validateAssignmentOperation(AssignmentOperationDecision d,Long org,Long complex,Long technicianId){
        if(d==null||!Boolean.TRUE.equals(d.allowed())||d.memberId()==null||d.memberId()<=0
            ||d.membershipId()==null||d.membershipId()<=0||org==null||org<=0||technicianId==null||technicianId<=0
            ||!Objects.equals(org,d.organizationId())||!Objects.equals(complex,d.complexId())
            ||!Objects.equals(technicianId,d.technicianId())||!"ADMIN".equals(d.role())||!"PERSONAL".equals(d.accountType())
            ||!("OWNER".equals(d.adminKind())||"DELEGATED".equals(d.adminKind()))
            ||!java.util.List.of("WORKORDER_ASSIGN").equals(d.permissionCodes())
            ||!("FACTORY".equals(d.organizationKind())&&complex==null||"BUILDING".equals(d.organizationKind())&&complex!=null&&complex>0))
            throw new BusinessException(ErrorCode.ORG_ACCESS_DENIED);
        return new AuthorizationDecision(d.memberId(),d.membershipId(),d.organizationId(),
            com.fixops.workorder.common.security.domain.MemberRole.ADMIN,true,"PERSONAL",null,complex,null);
    }

    private static final java.util.Set<String> BOOKING_OPERATIONS=java.util.Set.of(
        "BOOKING_READ","BOOKING_ADMIN_READ","BOOKING_STAFF_READ","BOOKING_REQUESTED_READ","BOOKING_WRITE","BOOKING_APPROVE");
    public record BookingOperationScope(Long organizationId,Long complexId,Long locationId,String operation){}
    public record BookingOperationDecision(Long memberId,Long membershipId,Long organizationId,Long complexId,Long locationId,
        String organizationKind,com.fixops.workorder.common.security.domain.MemberRole role,Boolean allowed,
        String accountType,String adminKind,String operation,Long occupancyVersion,Long homeLocationId){}
    public record BookingOperationResponse(Boolean success,BookingOperationDecision data){}
    public AuthorizationDecision checkBookingOperation(String bearer,Long org,Long complex,Long location,String operation){
        if(bearer==null||!bearer.startsWith("Bearer ")||bearer.substring(7).isBlank())throw new BusinessException(ErrorCode.UNAUTHENTICATED);
        validateScope(new AuthorizationScope(org,complex,location));
        if(operation==null||!BOOKING_OPERATIONS.contains(operation))throw new BusinessException(ErrorCode.INVALID_INPUT);
        if(key==null||key.length()<43)throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE);
        BookingOperationResponse response;
        try{
            response=client.post().uri("/internal/authorization/booking-operation/check")
                .header("Authorization",bearer).header("X-FixOps-Service","workorder")
                .header("X-FixOps-Service-Key",key).body(new BookingOperationScope(org,complex,location,operation))
                .retrieve().body(BookingOperationResponse.class);
        }catch(RestClientResponseException ex){
            if(ex.getStatusCode().value()==401)throw new BusinessException(ErrorCode.UNAUTHENTICATED);
            if(ex.getStatusCode().value()==403)throw new BusinessException(ErrorCode.ORG_ACCESS_DENIED);
            throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE);
        }catch(RestClientException ex){throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE);}
        if(response==null||!Boolean.TRUE.equals(response.success())||response.data()==null)throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE);
        return validateBookingOperation(response.data(),org,complex,location,operation);
    }
    static AuthorizationDecision validateBookingOperation(BookingOperationDecision d,Long org,Long complex,Long location,String op){
        if(op==null||!BOOKING_OPERATIONS.contains(op)||d==null||!Boolean.TRUE.equals(d.allowed())
            ||org==null||org<=0||(complex!=null&&complex<=0)||(location!=null&&location<=0)
            ||d.memberId()==null||d.memberId()<=0||d.membershipId()==null||d.membershipId()<=0
            ||!Objects.equals(org,d.organizationId())||!Objects.equals(complex,d.complexId())
            ||!Objects.equals(location,d.locationId())||!Objects.equals(op,d.operation())||d.role()==null
            ||!("FACTORY".equals(d.organizationKind())&&complex==null||"BUILDING".equals(d.organizationKind())&&complex!=null))
            throw new BusinessException(ErrorCode.ORG_ACCESS_DENIED);
        boolean personal="PERSONAL".equals(d.accountType())&&d.occupancyVersion()==null&&d.homeLocationId()==null;
        boolean allowed=switch(d.role()){
            case ADMIN -> personal&&("OWNER".equals(d.adminKind())||"DELEGATED".equals(d.adminKind()));
            case TECHNICIAN -> personal&&d.adminKind()==null&&!java.util.Set.of("BOOKING_ADMIN_READ","BOOKING_REQUESTED_READ").contains(op);
            case USER -> d.adminKind()==null&&!java.util.Set.of("BOOKING_ADMIN_READ","BOOKING_STAFF_READ").contains(op)
                &&(personal&&"FACTORY".equals(d.organizationKind())||"HOUSEHOLD".equals(d.accountType())&&"BUILDING".equals(d.organizationKind())
                    &&location!=null&&d.occupancyVersion()!=null&&d.occupancyVersion()>0&&d.homeLocationId()!=null&&d.homeLocationId()>0);
            default -> false;
        };
        if(!allowed)throw new BusinessException(ErrorCode.ORG_ACCESS_DENIED);
        var decision=new AuthorizationDecision(d.memberId(),d.membershipId(),d.organizationId(),d.role(),true,d.accountType(),d.occupancyVersion(),complex,location,d.homeLocationId());
        if(!decision.matchesResource(new AuthorizationScope(org,complex,location)))throw new BusinessException(ErrorCode.ORG_ACCESS_DENIED);
        return decision;
    }


    // 관련 회원 이름 일괄 조회
    public Map<Long, String> getMemberNames(String bearer, Long organizationId, Long complexId, Long locationId,
                                            MemberNameContext context, Long... memberIds) {

        // 1. Authorization 헤더 검증
        if (bearer == null || !bearer.startsWith("Bearer ") || bearer.substring(7).isBlank()) {

            throw new BusinessException(ErrorCode.UNAUTHENTICATED);
        }


        // 2. 조회 범위 검증
        validateScope(new AuthorizationScope(organizationId, complexId, locationId));


        // 3. 조회 목적 검증
        if (context == null || memberIds == null) {

            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }


        // 4. 회원 ID 정리
        List<Long> ids = Arrays.stream(memberIds).filter(Objects::nonNull).distinct().toList();


        // 5. 조회 대상이 없는 경우
        if (ids.isEmpty()) {

            return Map.of();
        }


        // 6. 회원 ID 유효성 및 최대 건수 검증
        if (ids.size() > 50 || ids.stream().anyMatch(id -> id <= 0)) {

            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }


        // 7. 내부 서비스 인증키 검증
        if (key == null || key.length() < 43) {

            throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE);
        }


        MemberNamesResponse response;


        try {

            // 8. Member 내부 API 호출
            response = client.post().uri("/internal/authorization/member-names").header("Authorization", bearer).header(
                    "X-FixOps-Service", "workorder").header("X-FixOps-Service-Key", key).body(
                    new MemberNamesScope(organizationId, complexId, locationId, context, ids)).retrieve().body(
                    MemberNamesResponse.class);

        } catch (RestClientResponseException ex) {

            int status = ex.getStatusCode().value();

            if (status == 401) {

                throw new BusinessException(ErrorCode.UNAUTHENTICATED);
            }


            if (status == 403) {

                throw new BusinessException(ErrorCode.ORG_ACCESS_DENIED);
            }


            throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE);

        } catch (RestClientException ex) {

            throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE);
        }


        // 9. Member 응답 유효성 검증
        if (response == null || !Boolean.TRUE.equals(response.success()) || response.data() == null) {

            throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE);
        }


        // 10. 회원 ID와 이름을 Map으로 변환
        Map<Long, String> names = new HashMap<>();

        for (MemberNameData member : response.data()) {

            // 요청하지 않은 회원 정보가 반환된 경우
            if (member == null || member.memberId() == null || !ids.contains(member.memberId())) {

                throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE);
            }


            // 유효한 이름만 저장
            if (member.displayName() != null && !member.displayName().isBlank()) {

                names.put(member.memberId(), member.displayName());
            }
        }


        // 11. 조회 결과 반환
        return Map.copyOf(names);
    }


    // 관련 회원 이름 단건 조회
    public String getMemberName(String bearer, Long organizationId, Long complexId, Long locationId,
                                MemberNameContext context, Long memberId) {

        // 조회 대상이 없는 경우
        if (memberId == null) {

            return null;
        }


        // 기존 일괄 조회 메서드 재사용
        return getMemberNames(bearer, organizationId, complexId, locationId, context, memberId).get(memberId);
    }
}
