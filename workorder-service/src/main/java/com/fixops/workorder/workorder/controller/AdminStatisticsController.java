package com.fixops.workorder.workorder.controller;
import com.fixops.workorder.common.response.ApiResponse;
import com.fixops.workorder.workorder.service.AdminStatisticsService;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
@RestController
@RequestMapping("/work-orders/statistics")
public class AdminStatisticsController {
    private final AdminStatisticsService service;
    public AdminStatisticsController(AdminStatisticsService service){this.service=service;}
    @GetMapping
    public ResponseEntity<?> read(@RequestHeader(value="Authorization",required=false) String bearer,
        @RequestParam Long organizationId,@RequestParam(required=false) Long complexId,
        @RequestParam(defaultValue="30") int days){
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ApiResponse.success(service.read(bearer,organizationId,complexId,days)));
    }
    @GetMapping("/audit")
    public ResponseEntity<?> audit(@RequestHeader(value="Authorization",required=false) String bearer,
        @RequestParam Long organizationId,@RequestParam(required=false) Long complexId,
        @RequestParam(required=false) Long beforeId,@RequestParam(defaultValue="50") int limit){
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ApiResponse.success(service.readAudit(bearer,organizationId,complexId,beforeId,limit)));
    }
}
