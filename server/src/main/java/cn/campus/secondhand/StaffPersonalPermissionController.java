package cn.campus.secondhand;

import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/admin/staff")
public class StaffPersonalPermissionController {
    private final ApiController api;
    private final JdbcTemplate db;
    private final StaffPermissionService permissions;
    public StaffPersonalPermissionController(ApiController api,JdbcTemplate db,StaffPermissionService permissions){this.api=api;this.db=db;this.permissions=permissions;}
    public record Update(long version,List<String> permissions,String reason) {}
    private long actor(String auth,long target){
        if(!permissions.personalEnabled())throw new ResponseStatusException(HttpStatus.CONFLICT,"当前运行版本尚未启用客服个人授权");
        long actor=((Number)api.staffAccount(auth).get("id")).longValue();
        Map<Long,Map<String,Object>> accounts=new HashMap<>();
        for(long id:new TreeSet<>(List.of(actor,target))){
            var rows=db.queryForList("SELECT role,status FROM sh_admin WHERE id=? FOR UPDATE",id);
            if(rows.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND,"工作人员不存在");
            accounts.put(id,rows.get(0));
        }
        var current=accounts.get(actor);
        if(((Number)current.get("status")).intValue()!=0)throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"账户已停用或退休");
        String role=String.valueOf(current.get("role"));
        StaffManagementScope.serviceOnly(role);permissions.require(role,actor,"staff:manage");
        if(!"SERVICE".equals(accounts.get(target).get("role")))throw new ResponseStatusException(HttpStatus.FORBIDDEN,"个人授权仅可配置客服，不能修改管理员或系统总管");
        return actor;
    }
    private Map<String,Object> profile(long id){
        var rows=db.queryForList("SELECT permissions,version FROM sh_staff_permission_profile WHERE staff_id=? FOR UPDATE",id);
        if(rows.size()!=1)throw new ResponseStatusException(HttpStatus.CONFLICT,"个人权限配置缺失，请检查版本迁移");
        return rows.get(0);
    }
    @GetMapping("/{id}/permissions") @Transactional
    public Map<String,Object> get(@RequestHeader(value="Authorization",required=false) String auth,@PathVariable long id){
        actor(auth,id);var profile=profile(id);
        return ok(Map.of("staffId",id,"version",profile.get("version"),"permissions",permissions.decode(String.valueOf(profile.get("permissions"))),
            "allowed",permissions.granted("SERVICE"),"effective",permissions.granted("SERVICE",id),
            "catalog",StaffPermissionService.CATALOG.stream().filter(StaffPermissionService.Permission::serviceAllowed).toList()));
    }
    @PutMapping("/{id}/permissions") @Transactional
    public Map<String,Object> update(@RequestHeader(value="Authorization",required=false) String auth,@PathVariable long id,@RequestBody Update body){
        String reason=StaffLifecycleController.reason(body.reason());long actor=actor(auth,id);
        Integer status=db.queryForObject("SELECT status FROM sh_admin WHERE id=?",Integer.class,id);
        if(status==null||status==2)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"已退休客服不能重新授权");
        Set<String> requested=permissions.validatedGrants("SERVICE",body.permissions());
        if(!permissions.granted("SERVICE").containsAll(requested))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"个人授权不能超过当前客服角色授权");
        var profile=profile(id);long version=((Number)profile.get("version")).longValue();
        if(version!=body.version())throw new ResponseStatusException(HttpStatus.CONFLICT,"授权已被其他操作修改，请刷新");
        Set<String> previous=permissions.decode(String.valueOf(profile.get("permissions")));
        if(previous.equals(requested))return ok(Map.of("version",version));
        db.update("UPDATE sh_staff_permission_profile SET permissions=?,version=version+1,updated_by=? WHERE staff_id=?",permissions.encode(requested),actor,id);
        api.auditStaffLifecycle(actor,"STAFF_PERSONAL_PERMISSION_UPDATE",id,"version="+(version+1)+";permissions="+permissions.encode(requested)+";reason="+reason);
        return ok(Map.of("version",version+1));
    }
    private static Map<String,Object> ok(Object data){return Map.of("code",0,"message","ok","data",data);}
}
