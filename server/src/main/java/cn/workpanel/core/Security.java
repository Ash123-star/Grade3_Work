package cn.workpanel.core;
import cn.workpanel.module.memory.application.*;
import cn.workpanel.module.memory.infrastructure.*;

import jakarta.servlet.*;
import jakarta.servlet.http.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.*;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.cors.*;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import java.io.IOException;
import java.util.*;

@Configuration
public class Security {
    @Bean public BCryptPasswordEncoder passwords() { return new BCryptPasswordEncoder(12); }
    @Bean public SecurityFilterChain apiSecurityChain(HttpSecurity http, CorsConfigurationSource cors) throws Exception { return http.csrf(c->c.disable()).cors(c->c.configurationSource(cors)).authorizeHttpRequests(a->a.anyRequest().permitAll()).sessionManagement(s->s.sessionCreationPolicy(org.springframework.security.config.http.SessionCreationPolicy.STATELESS)).build(); }
    @Bean public CorsConfigurationSource cors(@Value("${app.cors-origins}") String origins) {
        CorsConfiguration c=new CorsConfiguration(); c.setAllowedOrigins(Arrays.asList(origins.split(","))); c.setAllowedMethods(List.of("GET","POST","PUT","DELETE","OPTIONS")); c.setAllowedHeaders(List.of("Authorization","Content-Type","Idempotency-Key","Last-Event-ID","If-Match","If-None-Match")); c.setExposedHeaders(List.of("X-Trace-Id","Content-Disposition","Retry-After","ETag","X-Generated-File-Id"));
        UrlBasedCorsConfigurationSource source=new UrlBasedCorsConfigurationSource(); source.registerCorsConfiguration("/**",c); return source;
    }
    @Bean public FilterRegistrationBean<OncePerRequestFilter> authentication(Db db,Limiter limiter,WorkspaceAccessAudit accessAudit) {
        var filter=new OncePerRequestFilter() {
            @Override protected void doFilterInternal(HttpServletRequest r,HttpServletResponse s,FilterChain chain) throws IOException,ServletException {
                String trace=Db.id(); r.setAttribute("traceId",trace); s.setHeader("X-Trace-Id",trace);
                try {
                    String path=r.getRequestURI();
                    if(path.startsWith("/api/")&&!path.equals("/api/health")&&!(r.getMethod().equals("GET")&&path.startsWith("/api/assets/"))&&!path.startsWith("/api/openapi")&&!path.startsWith("/api/docs")&&!path.equals("/api/auth/departments")&&!path.equals("/api/auth/register")&&!path.equals("/api/auth/login")&&!r.getMethod().equals("OPTIONS")) {
                        Actor a=authenticate(db,r.getHeader("Authorization")); r.setAttribute("actor",a);
                        if(a.mustChange()&&!Set.of("/api/auth/password","/api/auth/me","/api/auth/logout").contains(path)) throw new ApiError(403,"PASSWORD_CHANGE_REQUIRED","首次登录请修改密码");
                        // 待确认账号仅可读取本人审核或重路由本人确认申请；对象归属由审核应用服务再校验。
                        boolean ownReviewRead=r.getMethod().equals("GET")&&(path.equals("/api/reviews")||path.matches("/api/reviews/[^/]+"))||r.getMethod().equals("POST")&&path.matches("/api/reviews/[^/]+/reroute");
                        boolean ownPush=(path.equals("/api/push/device")&&Set.of("PUT","DELETE").contains(r.getMethod()))||(path.equals("/api/push/preferences")&&Set.of("GET","PUT").contains(r.getMethod()))||(r.getMethod().equals("GET")&&path.matches("/api/push/open/[a-f0-9-]{36}"));
                        if(!a.status().equals("ACTIVE")&&!ownPush&&!Set.of("/api/auth/password","/api/auth/me","/api/auth/logout","/api/organization/membership-application").contains(path)&&!ownReviewRead) throw new ApiError(403,"MEMBERSHIP_PENDING","部门归属尚未确认");
                        limiter.check("api:"+a.id(),600,60);
                        if(path.startsWith("/api/admin/workspace/")) {
                            a.requireAdmin();
                            String target=path.substring("/api/admin/workspace".length());
                            if(!adminWorkspaceAllowed(target)&&!managementAllowed(target)) throw ApiError.notFound();
                            // 管理入口复用已鉴权业务 Controller，身份仍是本次请求从数据库读取的 Actor。
                            // 不根据 User-Agent 或可伪造客户端头改变 Android 的公共业务权限。
                            r.getRequestDispatcher("/api"+target).forward(r,s);
                            return;
                        }
                    }
                    chain.doFilter(r,s);
                } catch(ApiError e) { s.setStatus(e.status); if(e.retryAfterSeconds!=null) s.setHeader("Retry-After",e.retryAfterSeconds.toString()); s.setContentType("application/json;charset=UTF-8"); s.getWriter().write(db.write(GlobalExceptionHandler.body(e.code,e.getMessage(),r))); }
                finally { accessAudit.denied(r,s.getStatus()); }
            }
        };
        var registration=new FilterRegistrationBean<OncePerRequestFilter>(filter); registration.setOrder(-90); return registration;
    }
    public static boolean adminWorkspaceAllowed(String target){return target.startsWith("/ai-maps/")||target.startsWith("/ai-memories")||target.equals("/organization/audit")||target.equals("/organization/task-audit")||target.equals("/auth/me")||target.matches("/ai/work-(?:items|authorizations)(?:/[^/]+(?:/(?:messages|confirm|retry|cancel|stream|revoke))?)?")||Set.of("/ai/work-capabilities","/ai/work-authorization-options","/ai/work-authorization-policy").contains(target)||target.matches("/(?:procedures|tasks)/[^/]+")||target.matches("/attachments(?:/[^/]+)?");}
    public static boolean managementAllowed(String target) {
        return target.matches("/management/(?:accounts(?:/[^/]+(?:/revisions)?)?|items(?:/[^/]+)?|options|reviews(?:/[^/]+(?:/(?:decision|reroute))?)?)");
    }
    public static Actor authenticate(Db db,String authorization) {
        if(authorization==null||!authorization.startsWith("Bearer ")) throw new ApiError(401,"UNAUTHENTICATED","请登录");
        var users=db.rows("SELECT u.* FROM sessions s JOIN users u ON u.id=s.user_id WHERE s.token_hash=? AND s.expires_at>now() AND u.status<>'DISABLED'",Db.hash(authorization.substring(7)));
        if(users.isEmpty()) throw new ApiError(401,"SESSION_EXPIRED","会话失效"); return Actor.from(users.getFirst());
    }
}
