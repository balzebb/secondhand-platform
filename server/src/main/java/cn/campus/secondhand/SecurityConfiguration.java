package cn.campus.secondhand;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import java.io.IOException;
import java.util.*;

@Configuration
public class SecurityConfiguration {
    private final ApiController api;
    private final ObjectMapper json;
    public SecurityConfiguration(ApiController api,ObjectMapper json){this.api=api;this.json=json;}

    static boolean publicRequest(String method,String path) {
        if(method.equals("OPTIONS"))return true;
        if(method.equals("POST"))return Set.of("/api/auth/register","/api/auth/login","/api/auth/logout","/api/auth/recover-password","/api/admin/auth/login","/api/faq/ask","/api/assistant/ask").contains(path);
        if(!method.equals("GET"))return false;
        return Set.of("/api/products","/api/faq","/api/platform-information","/api/auth/recovery-availability").contains(path)
            || path.matches("/api/products/[0-9]+")
            || path.matches("/api/products/[0-9]+/images")
            || path.matches("/api/product-images/[a-fA-F0-9-]{36}");
    }
    @Bean
    SecurityFilterChain security(HttpSecurity http,
        @Value("${market.cors-origins:http://127.0.0.1:5173,http://127.0.0.1:5174,http://127.0.0.1:5175,http://127.0.0.1:5176,http://localhost:5173,http://localhost:5174,http://localhost:5175,http://localhost:5176}") String origins) throws Exception {
        var cors=new CorsConfiguration();
        cors.setAllowedOrigins(Arrays.stream(origins.split(",")).map(String::trim).filter(s->!s.isBlank()).toList());
        cors.setAllowedMethods(List.of("GET","POST","PUT","DELETE","OPTIONS"));
        cors.setAllowedHeaders(List.of("Authorization","Content-Type","Idempotency-Key"));
        cors.setExposedHeaders(List.of("X-Trace-Id"));
        cors.setAllowCredentials(false);
        var source=new UrlBasedCorsConfigurationSource();source.registerCorsConfiguration("/**",cors);
        http.cors(config->config.configurationSource(source))
            .csrf(config->config.disable())
            .sessionManagement(config->config.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .requestCache(config->config.disable())
            .formLogin(config->config.disable()).httpBasic(config->config.disable()).logout(config->config.disable())
            .authorizeHttpRequests(config->config
                .requestMatchers(request->publicRequest(request.getMethod(),request.getRequestURI())).permitAll()
                .requestMatchers("/api/admin/**").hasAnyRole("SUPER_ADMIN","ADMIN","SERVICE")
                .requestMatchers("/api/**").hasRole("MEMBER")
                .anyRequest().denyAll())
            .exceptionHandling(config->config
                .authenticationEntryPoint((request,response,error)->failure(response,401,"请登录后重试"))
                .accessDeniedHandler((request,response,error)->failure(response,403,"当前账户无权执行该操作")))
            .addFilterBefore(new TokenFilter(),UsernamePasswordAuthenticationFilter.class);
        return http.build();
    }
    private final class TokenFilter extends OncePerRequestFilter {
        @Override protected void doFilterInternal(HttpServletRequest request,HttpServletResponse response,FilterChain chain) throws IOException,ServletException {
            String path=request.getRequestURI(),header=request.getHeader("Authorization");
            boolean publicPath=publicRequest(request.getMethod(),path);
            if(publicPath && !(path.equals("/api/assistant/ask") && header!=null&&!header.isBlank())){chain.doFilter(request,response);return;}
            if(!path.startsWith("/api/")){chain.doFilter(request,response);return;}
            try {
                if(header==null||!header.matches("(?i)^Bearer\\s+[a-f0-9-]{36}$"))throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"登录令牌缺失或格式无效");
                String name,role;
                if(path.startsWith("/api/admin/")) {
                    var account=api.staffAccount(header);name="STAFF:"+account.get("id");role=String.valueOf(account.get("role"));
                } else {name="MEMBER:"+api.authenticatedMember(header);role="MEMBER";}
                var context=SecurityContextHolder.createEmptyContext();
                context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(name,null,List.of(new SimpleGrantedAuthority("ROLE_"+role))));
                SecurityContextHolder.setContext(context);
            } catch(ResponseStatusException error) {
                failure(response,error.getStatusCode().value(),error.getReason()==null?"请登录后重试":error.getReason());return;
            } catch(Exception error) {
                failure(response,500,"服务暂时无法完成身份验证，请凭追踪 ID 联系管理员");
                org.slf4j.LoggerFactory.getLogger(SecurityConfiguration.class).error("Token verification failed, traceId={}",response.getHeader("X-Trace-Id"),error);return;
            }
            chain.doFilter(request,response);
        }
    }
    private void failure(HttpServletResponse response,int status,String message) throws IOException {
        String trace=UUID.randomUUID().toString();
        response.setStatus(status);response.setContentType("application/json");response.setCharacterEncoding("UTF-8");
        response.setHeader("X-Trace-Id",trace);response.setHeader("Cache-Control","no-store");
        json.writeValue(response.getWriter(),Map.of("code",status*100,"message",message,"traceId",trace));
    }
}
