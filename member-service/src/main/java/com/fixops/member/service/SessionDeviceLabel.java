package com.fixops.member.service;

import java.util.Locale;

/** Display hint only; User-Agent is untrusted and is not a device identifier. */
public final class SessionDeviceLabel {
    private SessionDeviceLabel() {}
    public static String from(String userAgent) {
        if (userAgent == null || userAgent.isBlank()) return "Unknown";
        String ua = userAgent.substring(0, Math.min(userAgent.length(), 2048)).toLowerCase(Locale.ROOT);
        String os = ua.contains("iphone") || ua.contains("ipad") || ua.contains("ipod") ? "iOS/iPadOS"
                : ua.contains("android") ? "Android" : ua.contains("windows") ? "Windows"
                : ua.contains("macintosh") || ua.contains("mac os") ? "macOS"
                : ua.contains("linux") ? "Linux" : "Unknown OS";
        String browser = ua.contains("edg/") || ua.contains("edga/") || ua.contains("edgios/") || ua.contains("edge/") ? "Edge"
                : ua.contains("samsungbrowser/") ? "Samsung Internet"
                : ua.contains("opr/") || ua.contains("opios/") || ua.contains("opera") ? "Opera"
                : ua.contains("firefox/") || ua.contains("fxios/") ? "Firefox"
                : ua.contains("chrome/") || ua.contains("crios/") || ua.contains("chromium/") ? "Chrome"
                : ua.contains("safari/") ? "Safari" : "Unknown browser";
        return os + " · " + browser;
    }
}
