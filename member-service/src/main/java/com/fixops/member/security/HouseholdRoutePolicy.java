package com.fixops.member.security;

/** Direct service access must be at least as restrictive as gateway access.
 * Internal authorization/check also requires the caller's service credential.
 */
final class HouseholdRoutePolicy {
    private HouseholdRoutePolicy(){}
    static boolean allows(String method,String path){
        if(path==null||method==null)return false;
        return switch(method){
            case "GET" -> path.equals("/members/me")||path.equals("/members/me/notifications")||
                path.equals("/members/me/notifications/unread-count")||path.equals("/members/me/notifications/wait")||
                path.matches("/organizations/[1-9][0-9]{0,18}/complexes/[1-9][0-9]{0,18}/resident-units/mine");
            case "POST" -> path.equals("/members/logout")||path.equals("/internal/authorization/check")||path.equals("/internal/authorization/booking-operation/check") || path.equals("/internal/authorization/member-names") || path.equals("/internal/authorization/asset-report-read/check");
            case "PATCH" -> path.equals("/members/me/notifications/read-all")||
                path.matches("/members/me/notifications/[1-9][0-9]{0,18}/read");
            default -> false;
        };
    }
}
