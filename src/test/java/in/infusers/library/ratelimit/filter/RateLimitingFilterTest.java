package in.infusers.library.ratelimit.filter;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import in.infusers.library.ratelimit.alert.SecurityAlertService;
import in.infusers.library.ratelimit.config.IpSecurityProperties;
import in.infusers.library.ratelimit.config.RateLimitProperties;
import in.infusers.library.ratelimit.config.RateLimitStarterProperties;
import in.infusers.library.ratelimit.core.EndpointNormalizer;
import in.infusers.library.ratelimit.core.RateLimitingService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.endsWith;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RateLimitingFilterTest {

    @Mock
    private RateLimitingService rateLimitingService;
    @Mock
    private SecurityAlertService securityAlertService;

    private RateLimitProperties rateLimitProperties;
    private IpSecurityProperties ipSecurityProperties;
    private RateLimitingFilter filter;

    private void init() {
        EndpointNormalizer endpointNormalizer = new EndpointNormalizer(new RateLimitStarterProperties());
        rateLimitProperties = new RateLimitProperties();
        ipSecurityProperties = new IpSecurityProperties();
        filter = new RateLimitingFilter(rateLimitingService, rateLimitProperties, endpointNormalizer, securityAlertService, ipSecurityProperties);
    }

    @Test
    void usesDefaultConfigWhenNoPathRuleMatches() throws Exception {
        init();
        when(rateLimitingService.isAllowed(anyString(), eq(1000), any())).thenReturn(true);

        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRequestURI("/unmapped/path");
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertThat(response.getStatus()).isEqualTo(200);
    }

    @Test
    void unlimitedConfigSkipsRateLimitCheckEntirely() throws Exception {
        init();
        Map<String, RateLimitProperties.RateLimitConfig> paths = new HashMap<>();
        RateLimitProperties.RateLimitConfig unlimited = new RateLimitProperties.RateLimitConfig();
        unlimited.setLimit(-1);
        unlimited.setDuration(Duration.ofMinutes(1));
        paths.put("admin", unlimited);
        rateLimitProperties.setPaths(paths);

        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRequestURI("/admin/dashboard");
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertThat(response.getStatus()).isEqualTo(200);
        verify(rateLimitingService, never()).isAllowed(anyString(), anyInt(), any());
    }

    @Test
    void blocksAndAlertsWhenOverLimit() throws Exception {
        init();
        when(rateLimitingService.isAllowed(anyString(), anyInt(), any())).thenReturn(false);

        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRequestURI("/api/v1/orders");
        request.addHeader("User-Agent", "Mozilla/5.0");
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertThat(response.getStatus()).isEqualTo(429);
        verify(securityAlertService).alertApiRateLimitBreach(anyString());
    }

    @Test
    void normalizesDynamicSegmentsBeforeMatchingPathRule() throws Exception {
        init();
        Map<String, RateLimitProperties.RateLimitConfig> paths = new HashMap<>();
        RateLimitProperties.RateLimitConfig config = new RateLimitProperties.RateLimitConfig();
        config.setLimit(5);
        config.setDuration(Duration.ofMinutes(1));
        paths.put("users", config);
        rateLimitProperties.setPaths(paths);
        when(rateLimitingService.isAllowed(anyString(), eq(5), any())).thenReturn(true);

        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRequestURI("/users/42");
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        verify(rateLimitingService).isAllowed(anyString(), eq(5), any());
    }

    @Test
    void keysByRealClientIpBehindAConfiguredTrustedProxyInsteadOfTheProxysOwnAddress() throws Exception {
        // Without this, every request arriving through a real reverse proxy would bucket
        // under the proxy's single IP, letting one abusive client exhaust the shared counter
        // for every legitimate user behind it.
        init();
        ipSecurityProperties.getTrustedProxies().add("10.0.0.1");
        when(rateLimitingService.isAllowed(anyString(), anyInt(), any())).thenReturn(true);

        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("10.0.0.1");
        request.addHeader("X-Forwarded-For", "1.2.3.4");
        request.setRequestURI("/unmapped/path");
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        String expectedSafeIp = Base64.getUrlEncoder().encodeToString("1.2.3.4".getBytes(StandardCharsets.UTF_8));

        filter.doFilter(request, response, chain);

        verify(rateLimitingService).isAllowed(eq(expectedSafeIp + ":/unmapped/path"), anyInt(), any());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "/users/reset-password",
            "/users/reset%2Dpassword",
            "/users/%72eset-password",
            "/users;v=1/reset-password",
            "/users/reset-password;jsessionid=1",
            "//users//reset-password"})
    void everySpellingOfARouteGetsThatRoutesRuleAndOneBucket(String uri) throws Exception {
        init();
        setRules(Map.of("users", 10000, "users_reset-password", 20));
        when(rateLimitingService.isAllowed(anyString(), anyInt(), any())).thenReturn(true);

        filter.doFilter(requestFor(uri), new MockHttpServletResponse(), new MockFilterChain());

        verify(rateLimitingService).isAllowed(endsWith(":/users/reset-password"), eq(20), any());
    }

    @Test
    void theLongestMatchingRuleWins() throws Exception {
        init();
        // Six nested rules, so that a first-match over a HashMap cannot pass by luck of its ordering.
        setRules(Map.of("a", 1, "a_b", 2, "a_b_c", 3, "a_b_c_d", 4, "a_b_c_d_e", 5, "a_b_c_d_e_f", 6));
        when(rateLimitingService.isAllowed(anyString(), anyInt(), any())).thenReturn(true);

        for (String uri : List.of("/a/x", "/a/b/x", "/a/b/c/x", "/a/b/c/d/x", "/a/b/c/d/e/x", "/a/b/c/d/e/f/x")) {
            filter.doFilter(requestFor(uri), new MockHttpServletResponse(), new MockFilterChain());
        }

        InOrder inOrder = inOrder(rateLimitingService);
        for (int limit = 1; limit <= 6; limit++) {
            inOrder.verify(rateLimitingService).isAllowed(anyString(), eq(limit), any());
        }
    }

    private void setRules(Map<String, Integer> limits) {
        Map<String, RateLimitProperties.RateLimitConfig> paths = new HashMap<>();
        limits.forEach((path, limit) -> {
            RateLimitProperties.RateLimitConfig config = new RateLimitProperties.RateLimitConfig();
            config.setLimit(limit);
            config.setDuration(Duration.ofMinutes(1));
            paths.put(path, config);
        });
        rateLimitProperties.setPaths(paths);
    }

    private static MockHttpServletRequest requestFor(String uri) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRequestURI(uri);
        return request;
    }
}
