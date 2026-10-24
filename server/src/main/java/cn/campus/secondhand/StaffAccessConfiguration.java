package cn.campus.secondhand;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class StaffAccessConfiguration implements WebMvcConfigurer {
    private final ApiController api;
    private final StaffPermissionService permissions;

    public StaffAccessConfiguration(ApiController api,StaffPermissionService permissions) { this.api = api; this.permissions=permissions; }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new HandlerInterceptor() {
            @Override
            public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
                String path = request.getRequestURI();
                if ("OPTIONS".equals(request.getMethod()) || "/api/admin/auth/login".equals(path)) return true;
                var actor=api.staffAccount(request.getHeader("Authorization"));
                String role = String.valueOf(actor.get("role"));
                if (!roleAllowsPath(role,path)) throw new ResponseStatusException(HttpStatus.FORBIDDEN,"当前角色无权执行该操作");
                if(handler instanceof org.springframework.web.method.HandlerMethod method) {
                    String code=StaffPermissionService.endpoint(method.getBeanType().getSimpleName(),method.getMethod().getName());
                    if(!"SELF".equals(code))permissions.require(role,((Number)actor.get("id")).longValue(),code);
                } else throw new ResponseStatusException(HttpStatus.FORBIDDEN,"接口未配置权限");
                return true;
            }
        }).addPathPatterns("/api/admin/**");
    }

    static boolean roleAllowsPath(String role,String path) {
        if(path==null || !path.startsWith("/api/admin/"))return false;
        boolean accountOperation=path.startsWith("/api/admin/auth/");
        boolean supportOperation=path.equals("/api/admin/tickets") || path.startsWith("/api/admin/tickets/");
        return "SUPER_ADMIN".equals(role) || "ADMIN".equals(role)
                || "SERVICE".equals(role) && (accountOperation || supportOperation);
    }
}
