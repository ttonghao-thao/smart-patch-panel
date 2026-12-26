package com.smartpatch.panel.config;

import com.smartpatch.panel.common.FailureDetails;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.HandlerExceptionResolver;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 20)
@Slf4j
public class OperationFailureFilter extends OncePerRequestFilter implements WebMvcConfigurer {
    private static final String FAILURE = OperationFailureFilter.class.getName() + ".failure";

    @Override
    public void extendHandlerExceptionResolvers(List<HandlerExceptionResolver> resolvers) {
        // Observe handled exceptions without changing MVC advice, status codes or response bodies.
        resolvers.add(0, (request, response, handler, error) -> {
            request.setAttribute(FAILURE, error);
            return null;
        });
        resolvers.add(new PortOverviewSseDisconnectExceptionResolver());
    }

    @Override
    protected boolean shouldNotFilterAsyncDispatch() {
        return false;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Throwable escaped = null;
        try {
            chain.doFilter(request, response);
        } catch (IOException | ServletException | RuntimeException error) {
            escaped = error;
            throw error;
        } finally {
            int status = response.getStatus();
            if (escaped != null || status >= 400) {
                Throwable error = escaped != null ? escaped : (Throwable) request.getAttribute(FAILURE);
                Object route = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
                Object handler = request.getAttribute(HandlerMapping.BEST_MATCHING_HANDLER_ATTRIBUTE);
                String operation = handler instanceof HandlerMethod method
                    ? method.getBeanType().getSimpleName() + "." + method.getMethod().getName() : "-";
                Object reason = HttpStatus.resolve(status);
                if (error instanceof ResponseStatusException rejection && rejection.getReason() != null) {
                    String message = rejection.getReason();
                    // Exclude echoed values and credential-bearing diagnostics.
                    if (message.matches("[\\p{IsHan}a-zA-Z0-9 ，。、（）/._-]{1,256}")
                            && !message.matches("(?i).*(password|secret|token|community|bearer|密码|密钥|团体字).*")) {
                        reason = message;
                    }
                }
                log.atLevel(escaped != null || status >= 500 ? org.slf4j.event.Level.ERROR : org.slf4j.event.Level.WARN)
                    .log("HTTP operation failed method={} route={} handler={} status={} reason={} exception={}",
                        FailureDetails.field(request.getMethod()), FailureDetails.field(route), operation,
                        escaped != null && status < 400 ? "unhandled" : status,
                        escaped != null && status < 400 ? "unhandled" : reason, FailureDetails.describe(error));
            }
        }
    }
}
