package cn.workpanel.core;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** Authorize the resolved MVC mapping, never a client-supplied platform flag. */
@Configuration
public class WorkspaceBoundary implements WebMvcConfigurer, HandlerInterceptor {
    @Override public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(this).addPathPatterns("/api/**");
    }
    @Override public boolean preHandle(HttpServletRequest request,HttpServletResponse response,Object handler) {
        if ("OPTIONS".equals(request.getMethod())) return true;
        String path=String.valueOf(request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE));
        boolean web=Boolean.TRUE.equals(request.getAttribute("webAdmin"));
        boolean management=path.startsWith("/api/admin/") || path.startsWith("/api/hr/")
            || path.startsWith("/api/commerce/") || path.startsWith("/api/customer-operations");
        if(management && !web)throw ApiError.forbidden();
        if(web && (path.startsWith("/api/reviews")||path.equals("/api/customers/followup-plans")||path.endsWith("/progress")))throw ApiError.forbidden();
        return true;
    }
}
