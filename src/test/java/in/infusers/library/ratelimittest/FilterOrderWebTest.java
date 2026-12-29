package in.infusers.library.ratelimittest;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Bean;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import in.infusers.library.ratelimit.core.RateLimitingService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.endsWith;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The IP limiter against a real servlet container and security chain, with CORS configured through Spring MVC. */
@SpringBootTest(classes = FilterOrderWebTest.App.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class FilterOrderWebTest {

    private static final String ORIGIN = "https://app.example.com";

    @SpringBootConfiguration
    @EnableAutoConfiguration
    static class App {

        @Bean
        SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
            return http
                    .cors(Customizer.withDefaults())
                    .authorizeHttpRequests(requests -> requests.anyRequest().authenticated())
                    .exceptionHandling(errors -> errors
                            .authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))
                    .build();
        }

        @Bean
        WebMvcConfigurer corsMappings() {
            return new WebMvcConfigurer() {
                @Override
                public void addCorsMappings(CorsRegistry registry) {
                    registry.addMapping("/**").allowedOrigins(ORIGIN);
                }
            };
        }
    }

    @MockitoBean
    private RateLimitingService rateLimitingService;

    @Value("${local.server.port}")
    private int port;

    private final HttpClient client = HttpClient.newHttpClient();

    private HttpRequest.Builder request() {
        return HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/private"))
                .header("User-Agent", "Mozilla/5.0")
                .header("Origin", ORIGIN);
    }

    private HttpResponse<String> send(HttpRequest.Builder builder) throws Exception {
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void requestRefusedBySecurityIsStillCounted() throws Exception {
        when(rateLimitingService.isAllowed(any(), anyInt(), any())).thenReturn(true);

        assertThat(send(request()).statusCode()).isEqualTo(401);

        verify(rateLimitingService).isAllowed(startsWith("ip_security:"), anyInt(), any());
    }

    @Test
    void overTheLimitIsRefusedWithCorsHeadersBeforeSecurity() throws Exception {
        when(rateLimitingService.isAllowed(any(), anyInt(), any())).thenReturn(false);

        HttpResponse<String> response = send(request());

        assertThat(response.statusCode()).isEqualTo(429);
        assertThat(response.headers().allValues("Access-Control-Allow-Origin")).isEqualTo(List.of(ORIGIN));
    }

    @Test
    void originThatIsNotAllowedGetsNoCorsHeaders() throws Exception {
        when(rateLimitingService.isAllowed(any(), anyInt(), any())).thenReturn(false);

        HttpResponse<String> response = send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/private"))
                .header("User-Agent", "Mozilla/5.0")
                .header("Origin", "https://elsewhere.example.org"));

        assertThat(response.statusCode()).isEqualTo(403);
        assertThat(response.headers().firstValue("Access-Control-Allow-Origin")).isEmpty();
    }

    @Test
    void preflightIsCountedApartFromTheRequestsItPrecedes() throws Exception {
        when(rateLimitingService.isAllowed(any(), anyInt(), any())).thenReturn(true);

        HttpResponse<String> response = send(request()
                .method("OPTIONS", HttpRequest.BodyPublishers.noBody())
                .header("Access-Control-Request-Method", "GET"));

        assertThat(response.statusCode()).isEqualTo(200);
        verify(rateLimitingService).isAllowed(endsWith(":preflight"), anyInt(), any());
    }
}
