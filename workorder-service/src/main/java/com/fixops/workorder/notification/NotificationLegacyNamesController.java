package com.fixops.workorder.notification;

import com.fixops.workorder.common.response.BusinessException;
import com.fixops.workorder.common.response.ErrorCode;
import com.fixops.workorder.common.security.domain.MemberRole;
import com.fixops.workorder.common.security.dto.AuthorizationDecision;
import com.fixops.workorder.common.security.dto.AuthorizationScope;
import com.fixops.workorder.common.security.service.MemberAuthorizationService;
import com.fixops.workorder.report.domain.Report;
import com.fixops.workorder.report.domain.ReportStatus;
import com.fixops.workorder.report.repository.ReportRepository;
import com.fixops.workorder.workorder.domain.WorkOrder;
import com.fixops.workorder.workorder.repository.WorkOrderRepository;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/** Optional labels for existing legacy notification rows. Independently enforce
 * the same live report owner/staff and assigned-work policies as detail reads.
 * Not an inbox authorization or an alternate public resource API. */
@RestController
@RequestMapping("/internal/notifications/workorders")
public class NotificationLegacyNamesController {
    private static final Set<String> TYPES=Set.of("WORK_ORDER_REPORTED","WORK_ORDER_ASSIGNED","WORK_ORDER_COMPLETED");
    private final ReportRepository reports;
    private final WorkOrderRepository orders;
    private final MemberAuthorizationService authorization;
    private final String key;
    public NotificationLegacyNamesController(ReportRepository reports,WorkOrderRepository orders,
        MemberAuthorizationService authorization,@Value("${WORKORDER_NOTIFICATION_INTERNAL_KEY:}") String key){
        this.reports=reports;this.orders=orders;this.authorization=authorization;this.key=key;
    }
    public record Item(String eventType,Long resourceId){}
    public record Check(Long memberId,Long organizationId,Long complexId,List<Item> items){}
    public record NamedItem(String eventType,Long resourceId,String resourceName){}
    public record Result(Long memberId,Long organizationId,Long complexId,List<NamedItem> names){}
    @PostMapping("/read-names-batch")
    public ResponseEntity<Result> read(@RequestHeader(value="Authorization",required=false) String bearer,
        @RequestHeader(value="X-FixOps-Notification-Key",required=false) String supplied,@RequestBody Check request){
        if(key==null||key.length()<43||key.startsWith("REPLACE_")||supplied==null||bearer==null||!bearer.startsWith("Bearer ")||bearer.substring(7).isBlank()
            ||!MessageDigest.isEqual(key.getBytes(StandardCharsets.UTF_8),supplied.getBytes(StandardCharsets.UTF_8)))
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"UNAUTHENTICATED");
        if(request==null||!positive(request.memberId())||!positive(request.organizationId())||request.complexId()!=null&&!positive(request.complexId())
            ||request.items()==null||request.items().isEmpty()||request.items().size()>50
            ||request.items().stream().anyMatch(i->i==null||i.eventType()==null||!TYPES.contains(i.eventType())||!positive(i.resourceId()))
            ||new HashSet<>(request.items()).size()!=request.items().size())
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"INVALID_NOTIFICATION_BATCH");
        // ASSIGNED stores workOrderId. REPORTED and COMPLETED store reportId.
        var reportIds=request.items().stream().filter(i->!assigned(i)).map(Item::resourceId).distinct().toList();
        var orderIds=request.items().stream().filter(NotificationLegacyNamesController::assigned).map(Item::resourceId).distinct().toList();
        var reportMap=new HashMap<Long,Report>();
        var orderMap=new HashMap<Long,WorkOrder>();
        if(!reportIds.isEmpty())for(var report:reports.findAllById(reportIds)){
            if(reportIds.contains(report.getId())&&inScope(request,report.getOrganizationId(),report.getComplexId()))reportMap.put(report.getId(),report);
        }
        if(!orderIds.isEmpty())for(var order:orders.findAllById(orderIds)){
            if(orderIds.contains(order.getId())&&inScope(request,order.getOrganizationId(),order.getComplexId()))orderMap.put(order.getId(),order);
        }
        // Request-local decisions: once per staff domain, and at most once per
        // owner location. No cross-request caching, no per-resource staff RPC.
        var staff=reportMap.isEmpty()?null:optional(()->authorization.requireReportOperation(bearer,request.organizationId(),request.complexId(),"REPORT_READ"));
        var work=orderMap.isEmpty()?null:optional(()->authorization.requireWorkOrderOperation(bearer,request.organizationId(),request.complexId(),"WORKORDER_READ"));
        var owners=new HashMap<Long,Optional<AuthorizationDecision>>();
        long deadline=System.nanoTime()+java.time.Duration.ofSeconds(2).toNanos();
        var result=new ArrayList<NamedItem>();
        for(var item:request.items()){
            String name=null;
            if(assigned(item)){
                var order=orderMap.get(item.resourceId());
                if(order!=null&&staffDecision(work,request)&&(work.role()==MemberRole.ADMIN||Objects.equals(order.getAssignedTo(),work.memberId())))name=order.getTitle();
            }else{
                var report=reportMap.get(item.resourceId());
                if(report==null)continue;
                boolean allowed=staffDecision(staff,request)&&(staff.role()==MemberRole.ADMIN||report.getStatus()==ReportStatus.REPORTED&&report.getWorkOrderId()==null);
                if(!allowed&&Objects.equals(report.getReportedBy(),request.memberId())&&positive(report.getLocationId())){
                    // Same owner check as ReportAuthorization.requireOwner. Bound extra calls
                    // for many locations; unresolved labels are intentionally omitted.
                    var location=report.getLocationId();
                    if(!owners.containsKey(location)&&owners.size()<8&&System.nanoTime()-deadline<0)
                        owners.put(location,Optional.ofNullable(optional(()->authorization.requireMember(bearer,request.organizationId(),request.complexId(),location))));
                    var owner=owners.getOrDefault(location,Optional.empty()).orElse(null);
                    allowed=baseDecision(owner,request)&&owner.matchesResource(new AuthorizationScope(request.organizationId(),request.complexId(),location))
                        &&owner.ownsOccupancy(report.getReporterOccupancyVersion())
                        &&Objects.equals(owner.homeLocationId(),report.getReporterHomeLocationId());
                }
                if(allowed)name=report.getTitle();
            }
            if(name!=null&&!name.isBlank()&&name.length()<=500&&!name.chars().anyMatch(Character::isISOControl))
                result.add(new NamedItem(item.eventType(),item.resourceId(),name.strip()));
        }
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new Result(request.memberId(),request.organizationId(),request.complexId(),List.copyOf(result)));
    }
    private static boolean assigned(Item item){return "WORK_ORDER_ASSIGNED".equals(item.eventType());}
    private static boolean positive(Long id){return id!=null&&id>0;}
    private static boolean inScope(Check request,Long org,Long complex){return Objects.equals(request.organizationId(),org)&&Objects.equals(request.complexId(),complex);}
    private static boolean baseDecision(AuthorizationDecision decision,Check request){
        return decision!=null&&Boolean.TRUE.equals(decision.allowed())&&decision.validOccupancy()
            &&Objects.equals(request.memberId(),decision.memberId())&&Objects.equals(request.organizationId(),decision.organizationId());
    }
    private static boolean staffDecision(AuthorizationDecision decision,Check request){
        return baseDecision(decision,request)&&"PERSONAL".equals(decision.accountType())
            &&Objects.equals(request.complexId(),decision.complexId())&&(decision.role()==MemberRole.ADMIN||decision.role()==MemberRole.TECHNICIAN);
    }
    private static AuthorizationDecision optional(Supplier<AuthorizationDecision> read){
        try{return read.get();}catch(BusinessException ex){
            if(ex.getErrorCode()==ErrorCode.ORG_ACCESS_DENIED||ex.getErrorCode()==ErrorCode.RESOURCE_NOT_FOUND)return null;
            throw ex;
        }
    }
}
