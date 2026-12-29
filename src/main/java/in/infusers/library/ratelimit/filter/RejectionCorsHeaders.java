package in.infusers.library.ratelimit.filter;

import java.io.IOException;
import java.util.List;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.BeanFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.DefaultCorsProcessor;

/**
 * Puts the app's own CORS headers on a response that is refused before the app's CORS handling runs,
 * so that a browser on an allowed origin can read the status instead of seeing a network error.
 */
@Component
public class RejectionCorsHeaders {

    private static final Logger log = LoggerFactory.getLogger(RejectionCorsHeaders.class);

    /** Looked up in this order, as Spring Security does: an explicit source, then Spring MVC's mappings. */
    static final List<String> SOURCE_BEAN_NAMES = List.of("corsConfigurationSource", "mvcHandlerMappingIntrospector");

    private final BeanFactory beanFactory;
    private final DefaultCorsProcessor corsProcessor = new DefaultCorsProcessor();

    public RejectionCorsHeaders(BeanFactory beanFactory) {
        this.beanFactory = beanFactory;
    }

    /**
     * Adds the headers for this request, if the app has CORS configured for it.
     *
     * @return {@code false} when the origin is not allowed and the response has already been refused
     */
    boolean apply(HttpServletRequest request, HttpServletResponse response) throws IOException {
        for (String name : SOURCE_BEAN_NAMES) {
            if (beanFactory.containsBean(name)
                    && beanFactory.getBean(name) instanceof CorsConfigurationSource source) {
                try {
                    return corsProcessor.processRequest(source.getCorsConfiguration(request), request, response);
                } catch (RuntimeException e) {
                    log.warn("Could not add CORS headers to a rate-limit refusal: {}", e.toString());
                    return true;
                }
            }
        }
        return true;
    }
}
