package com.kanban.support;

import jakarta.servlet.http.HttpServletRequest;
import java.time.Duration;
import java.time.Instant;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.servlet.HandlerMapping;

@Aspect
@Component
public class RequestLoggingAspect {
    private static final Logger logger = LoggerFactory.getLogger(RequestLoggingAspect.class);

    @Around("within(@org.springframework.web.bind.annotation.RestController *)")
    public Object log(ProceedingJoinPoint joinPoint) throws Throwable {
        Instant start = Instant.now();
        ServletRequestAttributes attributes = (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
        HttpServletRequest request = attributes == null ? null : attributes.getRequest();
        String method = request == null ? "unknown" : request.getMethod();
        Object matchedRoute = request == null ? null : request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
        String route = matchedRoute == null ? "unknown" : matchedRoute.toString();
        String outcome = "error";
        String status = "unresolved";
        try {
            Object result = joinPoint.proceed();
            outcome = "success";
            status = result instanceof ResponseEntity<?> response
                    ? Integer.toString(response.getStatusCode().value()) : "200";
            return result;
        } finally {
            logger.info("method={} route={} status={} outcome={} durationMs={}", method, route,
                    status, outcome, Duration.between(start, Instant.now()).toMillis());
        }
    }
}
