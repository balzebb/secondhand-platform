package cn.campus.secondhand;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import org.springframework.beans.factory.ObjectProvider;
import java.util.*;

@RestController
@RequestMapping("/api/admin")
@CrossOrigin
public class RolePermissionController {
    private final ApiController api;
    private final JdbcTemplate db;
    private final StaffPermissionService permissions;
    private final ObjectProvider<RequestMappingHandlerMapping> mappings;
    public RolePermissionController(ApiController api,JdbcTemplate db,StaffPermissionService permissions,ObjectProvider<RequestMappingHandlerMapping> mappings) {
        this.api=api;this.db=db;this.permissions=permissions;this.mappings=mappings;
    }
    @GetMapping("/auth/permissions")
    public Map<String,Object> mine(@RequestHeader(value="Authorization",required=false) String auth) {
        var actor=api.staffAccount(auth);
        return ok(permissions.describe(String.valueOf(actor.get("role")),((Number)actor.get("id")).longValue()));
    }
    @GetMapping("/rbac")
    public Map<String,Object> list() {
        List<Map<String,Object>> roles=new ArrayList<>();
        for(String role:List.of("SUPER_ADMIN","ADMIN","SERVICE")) {
            Long version=role.equals("SUPER_ADMIN")?0L:db.queryForObject("SELECT version FROM sh_staff_role WHERE code=?",Long.class,role);
            roles.add(Map.of("role",role,"version",version,"permissions",permissions.granted(role),"allowed",permissions.ceiling(role),"editable",!role.equals("SUPER_ADMIN")));
        }
        var endpoints=mappings.getObject().getHandlerMethods().entrySet().stream()
            .filter(e->e.getKey().getPatternValues().stream().anyMatch(p->p.startsWith("/api/admin")))
            .map(e->Map.of("paths",e.getKey().getPatternValues(),"methods",e.getKey().getMethodsCondition().getMethods(),
                "permission",StaffPermissionService.endpoint(e.getValue().getBeanType().getSimpleName(),e.getValue().getMethod().getName()))).toList();
        return ok(Map.of("catalog",StaffPermissionService.CATALOG,"roles",roles,"endpoints",endpoints));
    }
    public record Update(long version,List<String> permissions) {}
    @PutMapping("/rbac/roles/{role}")
    @Transactional
    public Map<String,Object> update(@RequestHeader(value="Authorization",required=false) String auth,@PathVariable String role,
        @RequestBody Update body,HttpServletRequest request,HttpServletResponse response) {
        var actor=api.staffAccount(auth);
        if(!Set.of("ADMIN","SERVICE").contains(role))throw bad("系统总管权限不可修改；仅可配置管理员或客服角色");
        Set<String> grants=permissions.validatedGrants(role,body.permissions());
        Long version=db.queryForObject("SELECT version FROM sh_staff_role WHERE code=? FOR UPDATE",Long.class,role);
        if(version!=body.version())throw new ResponseStatusException(HttpStatus.CONFLICT,"权限已被其他操作修改，请刷新后重试");
        Set<String> previous=permissions.granted(role);
        if(previous.equals(grants))return ok(Map.of("version",version));
        db.update("DELETE FROM sh_staff_role_permission WHERE role_code=?",role);
        for(String code:grants)db.update("INSERT INTO sh_staff_role_permission(role_code,permission_code) VALUES (?,?)",role,code);
        db.update("UPDATE sh_staff_role SET version=version+1 WHERE code=?",role);
        String trace=UUID.randomUUID().toString();response.setHeader("X-Trace-Id",trace);
        Set<String> added=new TreeSet<>(grants);added.removeAll(previous);
        Set<String> removed=new TreeSet<>(previous);removed.removeAll(grants);
        String detail="role="+role+";version="+(version+1)+";added="+String.join(",",added)+";removed="+String.join(",",removed)+";trace="+trace+";ip="+request.getRemoteAddr();
        db.update("INSERT INTO sh_audit_log(actor_type,actor_id,action,biz_type,biz_id,detail) VALUES (?,?, 'ROLE_PERMISSION_UPDATE','ROLE',0,?)",actor.get("role"),actor.get("id"),detail.substring(0,Math.min(detail.length(),1000)));
        return ok(Map.of("version",version+1));
    }
    private static ResponseStatusException bad(String message){return new ResponseStatusException(HttpStatus.BAD_REQUEST,message);}
    private static Map<String,Object> ok(Object data){return Map.of("code",0,"message","ok","data",data);}
}
