package com.fixops.gateway.security;

import org.springframework.http.HttpMethod;

/** Explicit admission list; no generic staff, inventory, AI or internal routes. */
final class HouseholdRoutePolicy {
    private HouseholdRoutePolicy(){}
    static boolean allows(HttpMethod method,String path){
        if(path==null||method==null)return false;
        if(HttpMethod.GET.equals(method))return path.equals("/api/members/me")||
            path.equals("/api/members/me/notifications")||
            path.equals("/api/members/me/notifications/unread-count")||
            path.equals("/api/members/me/notifications/wait")||
            path.equals("/api/locations/household-unit")||
            path.equals("/api/assets/household-unit")||
            path.equals("/api/assets/report-options")||
            path.equals("/api/assets/public-facility-categories")||
            path.matches("/api/organizations/[1-9][0-9]{0,18}/complexes/[1-9][0-9]{0,18}/resident-units/mine")||
            path.equals("/api/schedules/requested-by-me")||
            path.equals("/api/schedules/available")||
            path.equals("/api/schedules/calendar/closed-days")||
            path.matches("/api/schedules/[1-9][0-9]{0,18}")||
            path.matches("/api/schedules/[1-9][0-9]{0,18}/proposals")||
            path.matches("/api/work-orders/report/my/[1-9][0-9]{0,18}/(booking-context|booking-history)")||
            // 본인 신고 사진 목록 조회
            path.matches("/api/work-orders/report/my/[1-9][0-9]{0,18}/photos") ||

            // 본인 신고 사진 원본 조회
            path.matches("/api/work-orders/report/my/[1-9][0-9]{0,18}/photos/[1-9][0-9]{0,18}") ||
            path.equals("/api/work-orders/report/my")||
            path.matches("/api/work-orders/report/my/[1-9][0-9]{0,18}");
        if(HttpMethod.POST.equals(method))return path.equals("/api/members/logout")||
            path.equals("/api/work-orders/report/create")||
            path.equals("/api/schedules")||
            path.matches("/api/schedules/[1-9][0-9]{0,18}/(cancel|proposals)")||
            path.matches("/api/schedules/[1-9][0-9]{0,18}/proposals/[1-9][0-9]{0,18}/(accept|reject)");
        if(HttpMethod.PATCH.equals(method))return path.equals("/api/members/me/notifications/read-all")||
            path.matches("/api/members/me/notifications/[1-9][0-9]{0,18}/read")||
            path.matches("/api/work-orders/report/[1-9][0-9]{0,18}");
        if(HttpMethod.DELETE.equals(method))return path.matches("/api/work-orders/report/[1-9][0-9]{0,18}");
        return false;
    }
}
