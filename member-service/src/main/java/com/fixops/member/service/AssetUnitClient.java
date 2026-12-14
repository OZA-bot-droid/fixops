package com.fixops.member.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;

@Component
public class AssetUnitClient {
    private final RestClient client;
    private final String key;
    public AssetUnitClient(@Value("${fixops.asset.url:http://127.0.0.1:8082}") String url,
        @Value("${fixops.internal.member-unit-key:}") String key){
        this.key=key;
        var factory=new JdkClientHttpRequestFactory(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build());
        factory.setReadTimeout(Duration.ofSeconds(3));
        this.client=RestClient.builder().baseUrl(url).requestFactory(factory).build();
    }
    public record Unit(Long locationId,Long organizationId,Long complexId,String locationType){}
    public Optional<Long> resolve(long org,long complex,String building,String unit){
        if(key.length()<43)throw unavailable();
        try{
            Unit result=client.post().uri("/internal/member/units/resolve")
                .headers(h->h.setBearerAuth(key))
                .body(Map.of("organizationId",org,"complexId",complex,"buildingNo",building,"unitNo",unit))
                .retrieve().body(Unit.class);
            if(result==null||result.locationId()==null||result.locationId()<=0||
                !Long.valueOf(org).equals(result.organizationId())||!Long.valueOf(complex).equals(result.complexId())||!"UNIT".equals(result.locationType()))throw unavailable();
            return Optional.of(result.locationId());
        }catch(RestClientResponseException ex){
            if(ex.getStatusCode().value()==404||ex.getStatusCode().value()==409)return Optional.empty();
            throw unavailable();
        }catch(org.springframework.web.client.RestClientException ex){throw unavailable();}
    }
    private ResponseStatusException unavailable(){return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"DEPENDENCY_UNAVAILABLE");}
    public record DirectUnit(Long locationId,String buildingNo,String unitNo){}
    public record DirectUnitList(Long organizationId,Long complexId,java.util.List<DirectUnit> units){}
    public java.util.List<DirectUnit> directUnits(long org,long complex){
        if(key.length()<43)throw unavailable();
        try {
            var result=client.get().uri(builder->builder.path("/internal/member/units/direct-options")
                .queryParam("organizationId",org).queryParam("complexId",complex).build())
                .headers(h->h.setBearerAuth(key)).retrieve().body(DirectUnitList.class);
            if(result==null||!Long.valueOf(org).equals(result.organizationId())||!Long.valueOf(complex).equals(result.complexId())||result.units()==null||result.units().size()>5000)throw unavailable();
            var ids=new java.util.HashSet<Long>();
            record Pair(String building,String unit){}
            var pairs=new java.util.HashSet<Pair>();
            for(var u:result.units()){
                if(u==null||u.locationId()==null||u.locationId()<=0||!validDirectCode(u.buildingNo())||!validDirectCode(u.unitNo())||!ids.add(u.locationId())||!pairs.add(new Pair(u.buildingNo(),u.unitNo())))throw unavailable();
            }
            return java.util.List.copyOf(result.units());
        } catch(org.springframework.web.client.RestClientException ex){throw unavailable();}
    }
    public record ReportTarget(Long organizationId,Long complexId,Long locationId,String locationType){}
    public ReportTarget reportTarget(long org,long complex,long location){
        if(key.length()<43)throw unavailable();
        try{
            var result=client.get().uri(b->b.path("/internal/member/units/report-target")
                .queryParam("organizationId",org).queryParam("complexId",complex).queryParam("locationId",location).build())
                .headers(h->h.setBearerAuth(key)).retrieve().body(ReportTarget.class);
            if(result==null||!Long.valueOf(org).equals(result.organizationId())||!Long.valueOf(complex).equals(result.complexId())
                ||!Long.valueOf(location).equals(result.locationId())||result.locationType()==null||!java.util.Set.of("UNIT","COMMON_AREA","BUILDING","COMPLEX").contains(result.locationType()))throw unavailable();
            return result;
        }catch(RestClientResponseException ex){
            if(ex.getStatusCode().value()==403||ex.getStatusCode().value()==404)
                throw new ResponseStatusException(HttpStatus.FORBIDDEN,"ORG_ACCESS_DENIED");
            throw unavailable();
        }catch(org.springframework.web.client.RestClientException ex){throw unavailable();}
    }
    private static boolean validDirectCode(String code){return code!=null&&!code.isBlank()&&code.length()<=40&&code.equals(code.trim());}

}
