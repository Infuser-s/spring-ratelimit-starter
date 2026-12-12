package in.infusers.library.ratelimit.filter;

import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import in.infusers.library.ratelimit.alert.SecurityAlertService;
import in.infusers.library.ratelimit.config.IpSecurityProperties;
import in.infusers.library.ratelimit.core.ClientIpResolver;
import in.infusers.library.ratelimit.core.IpRangeMatcher;
import in.infusers.library.ratelimit.core.RateLimitingService;

/** IP-based security rate limiter. First in the filter chain (Order 1). */
@Component
@Order(1)
public class IPSecurityRateLimitFilter implements Filter {

    /** User-agent fragments of common scanners (matched case-insensitively). */
    static final List<String> SCANNER_USER_AGENTS = List.of("sqlmap", "nikto", "nmap", "masscan", "zap");

    /**
     * Probe prefixes flagged only at the root of the app path (after the context path), so an app's own
     * admin APIs such as {@code /api/v1/x/admin/list} are not treated as scanner traffic. Any root path
     * starting with one counts ({@code /admin}, {@code /admin.php}, {@code /administrator},
     * {@code /adminer}, {@code /admin;jsessionid=x}).
     */
    static final List<String> ROOT_PROBE_PATHS = List.of("/admin");

    /** Probe paths that no real route uses, flagged anywhere in the path. */
    static final List<String> ANYWHERE_PROBE_PATHS = List.of("/.env", "/wp-admin", "/phpmyadmin");

    private static final Pattern REPEATED_SLASHES = Pattern.compile("/{2,}");

    private final RateLimitingService rateLimitingService;
    private final IpSecurityProperties ipSecurityProperties;
    private final SecurityAlertService securityAlertService;

    public IPSecurityRateLimitFilter(RateLimitingService rateLimitingService,
                                      IpSecurityProperties ipSecurityProperties,
                                      SecurityAlertService securityAlertService) {
        this.rateLimitingService = rateLimitingService;
        this.ipSecurityProperties = ipSecurityProperties;
        this.securityAlertService = securityAlertService;
    }

    @Override
    public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
            throws IOException, ServletException {

        HttpServletRequest httpRequest = (HttpServletRequest) request;
        HttpServletResponse httpResponse = (HttpServletResponse) response;
        String clientIp = ClientIpResolver.resolve(httpRequest, ipSecurityProperties.getTrustedProxies());

        if (shouldBypassRateLimit(clientIp, httpRequest)) {
            chain.doFilter(request, response);
            return;
        }

        int maxRequests = ipSecurityProperties.getMaxRequestsPerMinute();
        int suspiciousThreshold = ipSecurityProperties.getSuspiciousThreshold();

        boolean isSuspicious = determineSuspiciousActivity(httpRequest);
        int effectiveLimit = isSuspicious ? suspiciousThreshold : maxRequests;

        String rateLimitKey = "ip_security:" + clientIp + (isSuspicious ? ":suspicious" : "");

        if (!rateLimitingService.isAllowed(rateLimitKey, effectiveLimit, Duration.ofMinutes(1))) {
            String reason = isSuspicious ? "Suspicious activity" : "High request rate";
            rateLimitingService.logRateLimitEvent("IP_SECURITY", clientIp, reason, clientIp, httpRequest.getHeader("User-Agent"));
            securityAlertService.alertIpBreach(clientIp, isSuspicious, reason);

            httpResponse.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
            httpResponse.setHeader("X-RateLimit-Type", "Security");
            httpResponse.setHeader("Content-Type", "text/plain");
            httpResponse.getWriter().write("Rate limit exceeded for security reasons");
            return;
        }

        chain.doFilter(request, response);
    }

    private boolean determineSuspiciousActivity(HttpServletRequest request) {
        String userAgent = request.getHeader("User-Agent");

        if (userAgent == null || userAgent.trim().isEmpty()) {
            return true;
        }

        String lowerUserAgent = userAgent.toLowerCase(Locale.ROOT);
        for (String scannerAgent : SCANNER_USER_AGENTS) {
            if (lowerUserAgent.contains(scannerAgent)) {
                return true;
            }
        }

        return isProbePath(appPath(request));
    }

    /** The request path without the context path, so root-anchored probes still match under one. */
    private static String appPath(HttpServletRequest request) {
        String uri = request.getRequestURI();
        String contextPath = request.getContextPath();
        if (uri == null) {
            return "";
        }
        if (contextPath != null && contextPath.length() > 1 && uri.startsWith(contextPath)
                && (uri.length() == contextPath.length() || uri.charAt(contextPath.length()) == '/')) {
            return uri.substring(contextPath.length());
        }
        return uri;
    }

    /** True when the app path looks like a scanner probe; case-insensitive, repeated slashes collapsed. */
    static boolean isProbePath(String path) {
        String lowerPath = REPEATED_SLASHES.matcher(path).replaceAll("/").toLowerCase(Locale.ROOT);
        for (String probe : ROOT_PROBE_PATHS) {
            if (lowerPath.startsWith(probe)) {
                return true;
            }
        }
        for (String probe : ANYWHERE_PROBE_PATHS) {
            if (lowerPath.contains(probe)) {
                return true;
            }
        }
        return false;
    }

    private boolean shouldBypassRateLimit(String clientIp, HttpServletRequest request) {
        if (ipSecurityProperties.getWhitelistedIps().contains(clientIp)) {
            return true;
        }
        if (isIpInCidrRange(clientIp)) {
            return true;
        }
        if (isExemptUserAgent(request)) {
            return true;
        }
        if (hasValidInternalApiKey(request)) {
            return true;
        }
        return false;
    }

    private boolean isExemptUserAgent(HttpServletRequest request) {
        String userAgent = request.getHeader("User-Agent");
        if (!StringUtils.hasText(userAgent)) {
            return false;
        }
        return ipSecurityProperties.getExemptUserAgents().stream()
                .anyMatch(exemptAgent -> userAgent.contains(exemptAgent));
    }

    private boolean hasValidInternalApiKey(HttpServletRequest request) {
        String apiKeyHeader = ipSecurityProperties.getInternalTools().getApiKeyHeader();
        String providedApiKey = request.getHeader(apiKeyHeader);

        if (!StringUtils.hasText(providedApiKey)) {
            return false;
        }
        return ipSecurityProperties.getInternalTools().getValidApiKeys().contains(providedApiKey);
    }

    private boolean isIpInCidrRange(String clientIp) {
        return ipSecurityProperties.getWhitelistedCidrs().stream()
                .anyMatch(cidr -> IpRangeMatcher.matches(clientIp, cidr));
    }
}
