package com.oacloud.system.audit;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Component;

@Component
public class AuditClientInfoResolver {

    public AuditClientInfo resolve(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        String ip = forwarded == null || forwarded.isBlank()
                ? request.getHeader("X-Real-IP") : forwarded.split(",")[0].trim();
        if (ip == null || ip.isBlank()) ip = request.getRemoteAddr();
        String agent = request.getHeader("User-Agent");
        return new AuditClientInfo(limit(ip, 50), browserName(agent), deviceName(agent));
    }

    private String browserName(String agent) {
        if (agent == null || agent.isBlank()) return "未知浏览器";
        if (agent.contains("Edg/")) return "Microsoft Edge";
        if (agent.contains("Chrome/")) return "Google Chrome";
        if (agent.contains("Firefox/")) return "Mozilla Firefox";
        if (agent.contains("Safari/") && !agent.contains("Chrome/")) return "Safari";
        return "其他浏览器";
    }

    private String deviceName(String agent) {
        if (agent == null || agent.isBlank()) return "未知设备";
        String value = agent.toLowerCase();
        if (value.contains("ipad") || value.contains("tablet")) return "平板设备";
        if (value.contains("mobile") || value.contains("android") || value.contains("iphone")) return "移动设备";
        if (value.contains("windows")) return "Windows 电脑";
        if (value.contains("macintosh") || value.contains("mac os")) return "Mac 电脑";
        if (value.contains("linux")) return "Linux 电脑";
        return "其他设备";
    }

    private String limit(String value, int max) {
        if (value == null) return null;
        return value.length() <= max ? value : value.substring(0, max);
    }
}
