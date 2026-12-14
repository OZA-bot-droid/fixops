package com.fixops.asset.common.security;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Set;
import java.util.Objects;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.server.ResponseStatusException;
import com.fixops.asset.common.enums.IndustryType;

/** Gateway가 인증 후 전달한 사용자 ID·역할·조직 범위로 Asset 도메인 접근 권한을 확인한다. */
@Component
public class AssetAuthorization {
    private final RestClient client;
    private final String key;
    public AssetAuthorization(@Value("${fixops.member.url:http://127.0.0.1:8081}") String url,
                                 @Value("${fixops.internal.asset-authz-key:}") String key) {
        this.key=key;
        var factory=new JdkClientHttpRequestFactory(HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).connectTimeout(Duration.ofSeconds(2)).build());
        factory.setReadTimeout(Duration.ofSeconds(3));
        this.client=RestClient.builder().baseUrl(url).requestFactory(factory)
            .defaultStatusHandler(status -> !status.is2xxSuccessful() && !status.isError(), (request,response) -> {throw unavailable();}).build();
    }
    public record Scope(Long organizationId,Long complexId,Long locationId){}
    public record Decision(Long memberId,Long membershipId,Long organizationId,String organizationKind,String role,Boolean allowed,String accountType,Long occupancyVersion){
        public Decision(Long memberId,Long membershipId,Long organizationId,String organizationKind,String role,Boolean allowed){
            this(memberId,membershipId,organizationId,organizationKind,role,allowed,null,null);
        }
        public boolean household(){return "HOUSEHOLD".equals(accountType);}
        public boolean validScope(){
            return household() ? "USER".equals(role) && "BUILDING".equals(organizationKind) && occupancyVersion!=null && occupancyVersion>0
                : (accountType==null||"PERSONAL".equals(accountType)) && occupancyVersion==null;
        }
    }
    public record Envelope(Boolean success,Decision data){}
    public Decision requireAssetRead(String bearer,Long org,Long complex){
        return requireOperation(bearer,org,complex,"ASSET_READ",true);
    }
    public Decision requireLocationRead(String bearer,Long org,Long complex){
        return requireOperation(bearer,org,complex,"LOCATION_READ",true);
    }
    public Decision requireAssetWrite(String bearer,Long org,Long complex){
        return requireOperation(bearer,org,complex,"ASSET_WRITE",false);
    }
    public Decision requireLocationWrite(String bearer,Long org,Long complex){
        return requireOperation(bearer,org,complex,"LOCATION_WRITE",false);
    }
    public Decision requireLocationStatusWrite(String bearer,Long org,Long complex){
        return requireOperation(bearer,org,complex,"LOCATION_STATUS_WRITE",false);
    }
    /** 조직 USER와 현재 거주 중인 HOUSEHOLD에 실제 공용설비 조회만 허용한다. */
    public Decision requireReportOptionsRead(String bearer,Long org,Long complex){
        return requireReportRead(bearer,org,complex,"REPORT_OPTIONS_READ");
    }
    /** USER 및 현재 거주 중인 HOUSEHOLD가 집 안 수리 유형을 조회한다. */
    public Decision requireReportCategoriesRead(String bearer,Long org,Long complex){
        return requireReportRead(bearer,org,complex,"REPORT_CATEGORIES_READ");
    }
    /** 공용시설 종류는 ADMIN·TECHNICIAN·USER와 현재 거주 중인 HOUSEHOLD에 읽기만 허용한다. */
    public Decision requirePublicFacilityCategoriesRead(String bearer,Long org,Long complex){
        return requireReportRead(bearer,org,complex,"PUBLIC_FACILITY_CATEGORIES_READ");
    }
    /** Category definitions belong to the organization, not a complex. */
    public Decision requireOrganizationWrite(String bearer,Long org){
        return requireOperation(bearer,org,null,"CATEGORY_WRITE",false);
    }
    public record OperationScope(Long organizationId,Long complexId,String operation){}
    public record OperationDecision(Long memberId,Long membershipId,Long organizationId,Long complexId,
        String organizationKind,String role,Boolean allowed,String accountType,String adminKind,String operation){}
    public record OperationEnvelope(Boolean success,OperationDecision data){}
    public record ReportReadScope(Long organizationId,Long complexId,String operation){}
    public record ReportReadDecision(Long memberId,Long membershipId,Long organizationId,Long complexId,
        String organizationKind,String role,Boolean allowed,String accountType,Long occupancyVersion,
        String adminKind,String operation){}
    public record ReportReadEnvelope(Boolean success,ReportReadDecision data){}

    /** 신고용 읽기 API만 Member의 단지 범위 인가를 거치며 설비 변경 권한은 포함하지 않는다. */
    private Decision requireReportRead(String bearer,Long org,Long complex,String operation){
        if(bearer==null||!bearer.startsWith("Bearer ")||bearer.length()<=7)
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"UNAUTHENTICATED");
        if(org==null||org<=0||complex==null||complex<=0)throw denied();
        if(key.length()<43)throw unavailable();
        ReportReadEnvelope response;
        try{
            response=client.post().uri("/internal/authorization/asset-report-read/check")
                .header("Authorization",bearer).header("X-FixOps-Service","asset")
                .header("X-FixOps-Service-Key",key).body(new ReportReadScope(org,complex,operation))
                .retrieve().body(ReportReadEnvelope.class);
        }catch(RestClientResponseException ex){
            int status=ex.getStatusCode().value();
            if(status==401)throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"UNAUTHENTICATED");
            if(status==403)throw denied();
            throw unavailable();
        }catch(RestClientException ex){throw unavailable();}
        if(response==null||!Boolean.TRUE.equals(response.success())||response.data()==null)throw unavailable();
        return validateReportRead(response.data(),org,complex,operation);
    }

    static Decision validateReportRead(ReportReadDecision d,Long org,Long complex,String operation){
        boolean household="HOUSEHOLD".equals(d.accountType());
        boolean roleAllowed=switch(operation){
            case "REPORT_CATEGORIES_READ","REPORT_OPTIONS_READ" -> "USER".equals(d.role());
            case "PUBLIC_FACILITY_CATEGORIES_READ" -> Set.of("ADMIN","TECHNICIAN","USER").contains(d.role());
            default -> false;
        };
        boolean accountAllowed=household
            ? "USER".equals(d.role())&&d.occupancyVersion()!=null&&d.occupancyVersion()>0
            : "PERSONAL".equals(d.accountType())&&d.occupancyVersion()==null;
        boolean adminScope=!"ADMIN".equals(d.role())||Set.of("OWNER","DELEGATED").contains(d.adminKind());
        if(!Boolean.TRUE.equals(d.allowed())||d.memberId()==null||d.memberId()<=0||d.membershipId()==null||d.membershipId()<=0
            ||!Objects.equals(org,d.organizationId())||!Objects.equals(complex,d.complexId())
            ||!"BUILDING".equals(d.organizationKind())||!operation.equals(d.operation())
            ||!roleAllowed||!accountAllowed||!adminScope)
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,"ORG_ACCESS_DENIED");
        return new Decision(d.memberId(),d.membershipId(),org,d.organizationKind(),d.role(),true,d.accountType(),d.occupancyVersion());
    }

    private Decision requireOperation(String bearer,Long org,Long complex,String operation,boolean technicianRead){
        if(bearer==null||!bearer.startsWith("Bearer ")||bearer.length()<=7)
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"UNAUTHENTICATED");
        if(org==null||org<=0||(complex!=null&&complex<=0))throw denied();
        if(key.length()<43)throw unavailable();
        OperationEnvelope response;
        try{
            response=client.post().uri("/internal/authorization/asset-operation/check")
                .header("Authorization",bearer).header("X-FixOps-Service","asset")
                .header("X-FixOps-Service-Key",key).body(new OperationScope(org,complex,operation))
                .retrieve().body(OperationEnvelope.class);
        }catch(RestClientResponseException ex){
            int status=ex.getStatusCode().value();
            if(status==401)throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"UNAUTHENTICATED");
            if(status==403)throw denied();
            throw unavailable();
        }catch(RestClientException ex){throw unavailable();}
        if(response==null||!Boolean.TRUE.equals(response.success())||response.data()==null)throw unavailable();
        return validateOperation(response.data(),org,complex,operation,technicianRead);
    }
    static Decision validateOperation(OperationDecision d,Long org,Long complex,String operation,boolean technicianRead){
        boolean category="CATEGORY_WRITE".equals(operation);
        boolean admin="ADMIN".equals(d.role())&&("OWNER".equals(d.adminKind())||(!category&&"DELEGATED".equals(d.adminKind())));
        boolean technician=technicianRead&&"TECHNICIAN".equals(d.role())&&d.adminKind()==null;
        boolean scope=category ? complex==null&&("BUILDING".equals(d.organizationKind())||"FACTORY".equals(d.organizationKind()))
            : ("BUILDING".equals(d.organizationKind())&&complex!=null)||("FACTORY".equals(d.organizationKind())&&complex==null);
        if(!Boolean.TRUE.equals(d.allowed())||d.memberId()==null||d.memberId()<=0||d.membershipId()==null||d.membershipId()<=0
            ||!Objects.equals(org,d.organizationId())||!Objects.equals(complex,d.complexId())||!operation.equals(d.operation())
            ||!"PERSONAL".equals(d.accountType())||!scope||!(admin||technician))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,"ORG_ACCESS_DENIED");
        return new Decision(d.memberId(),d.membershipId(),org,d.organizationKind(),d.role(),true,"PERSONAL",null);
    }
    public void requireIndustry(Decision decision,IndustryType requestedIndustry){
        if(decision==null||decision.organizationKind()==null)
            throw unavailable();
        if(!requestedIndustry.name().equals(decision.organizationKind()))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,"ORGANIZATION_INDUSTRY_MISMATCH");
    }
    public IndustryType organizationIndustry(Decision decision){
        try {
            return IndustryType.valueOf(decision.organizationKind());
        } catch (RuntimeException exception) {
            throw unavailable();
        }
    }
    public Decision requireHouseholdUnitRead(String bearer,Long org,Long complex,Long location){
        if(complex==null||location==null||location<=0)throw denied();
        var d=require(bearer,org,complex,location,Set.of("USER"));
        if(!d.household())throw denied();
        return d;
    }
    private Decision require(String bearer,Long org,Long complex,Set<String> roles){
        var d=require(bearer,org,complex,null,roles);
        if(d.household())throw denied();
        return d;
    }
    private Decision require(String bearer,Long org,Long complex,Long location,Set<String> roles){
        if(bearer==null||!bearer.startsWith("Bearer ")||bearer.length()<=7)
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"UNAUTHENTICATED");
        if(key.length()<43)throw unavailable();
        Envelope response;
        try{
            response=client.post().uri("/internal/authorization/check")
                .header("Authorization",bearer).header("X-FixOps-Service","asset")
                .header("X-FixOps-Service-Key",key).body(new Scope(org,complex,location))
                .retrieve().body(Envelope.class);
        }catch(RestClientResponseException ex){
            int status=ex.getStatusCode().value();
            if(status==401)throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"UNAUTHENTICATED");
            if(status==403)throw denied();
            throw unavailable();
        }catch(RestClientException ex){throw unavailable();}
        if(response==null||!Boolean.TRUE.equals(response.success())||response.data()==null)throw unavailable();
        var d=response.data();
        if(!Boolean.TRUE.equals(d.allowed())||d.memberId()==null||d.memberId()<=0||d.membershipId()==null||d.membershipId()<=0||!org.equals(d.organizationId())||d.organizationKind()==null||d.role()==null||!roles.contains(d.role())||!d.validScope())throw denied();
        return d;
    }
    private ResponseStatusException denied(){return new ResponseStatusException(HttpStatus.FORBIDDEN,"ORG_ACCESS_DENIED");}
    private ResponseStatusException unavailable(){return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"DEPENDENCY_UNAVAILABLE");}
}
