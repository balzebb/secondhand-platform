package cn.campus.secondhand;

import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/admin/staff")
public class StaffLifecycleController {
    private final ApiController api;
    private final JdbcTemplate db;
    private final StaffPermissionService permissions;
    public StaffLifecycleController(ApiController api,JdbcTemplate db,StaffPermissionService permissions){this.api=api;this.db=db;this.permissions=permissions;}
    public record Retirement(String reason) {}
    public record Transfer(long targetStaffId,String reason) {}
    static String reason(String value){
        if(value==null||value.isBlank()||value.trim().length()>500)throw bad("请填写1至500字的操作原因");
        return value.trim();
    }
    static void requireRecipient(String actorRole,long actorId,long recipientId,String recipientRole,long recipientStatus,boolean escalated){
        if(recipientStatus!=0)throw bad("接手账户必须处于启用状态");
        if(!Set.of("SUPER_ADMIN","ADMIN","SERVICE").contains(recipientRole))throw bad("接手账户角色无效");
        if("ADMIN".equals(actorRole)&&!"SERVICE".equals(recipientRole)&&recipientId!=actorId)throw forbidden();
        if(escalated&&"SERVICE".equals(recipientRole))throw bad("已上报工单只能由管理员或系统总管接手");
    }
    private Map<Long,Map<String,Object>> lockAccounts(Collection<Long> ids){
        var result=new LinkedHashMap<Long,Map<String,Object>>();
        for(long id:new TreeSet<>(ids)){
            var rows=db.queryForList("SELECT id,role,status FROM sh_admin WHERE id=? FOR UPDATE",id);
            if(rows.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND,"工作人员不存在");
            result.put(id,rows.get(0));
        }
        return result;
    }
    private String actorRole(Map<String,Object> actor){
        if(number(actor,"status")!=0)throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"工作台账户已停用或退休");
        String role=String.valueOf(actor.get("role"));
        StaffManagementScope.serviceOnly(role);permissions.require(role,"staff:manage");return role;
    }
    @PostMapping("/{id}/retire") @Transactional
    public Map<String,Object> retire(@RequestHeader(value="Authorization",required=false) String auth,@PathVariable long id,@RequestBody Retirement body){
        String note=reason(body.reason());long actor=number(api.staffAccount(auth),"id");
        var accounts=lockAccounts(List.of(actor,id));String role=actorRole(accounts.get(actor));
        var target=accounts.get(id);StaffManagementScope.requireTarget(role,String.valueOf(target.get("role")));
        if(actor==id)throw bad("不能退休当前账户");
        if(number(target,"status")==2)return ok(Map.of("retired",true,"alreadyRetired",true));
        var pending=db.queryForList("SELECT id FROM sh_support_ticket WHERE handler_id=? AND deleted=0 AND status IN ('WAITING','PROCESSING','ESCALATED') ORDER BY id FOR UPDATE",id);
        if(!pending.isEmpty())throw bad("仍有未完成工单，请先转交后退休");
        if(db.update("UPDATE sh_admin SET status=2 WHERE id=? AND status<>2",id)!=1)throw bad("账户状态已变化，请刷新");
        api.auditStaffLifecycle(actor,"STAFF_RETIRE",id,note);
        api.revokeStaffSessionsAfterCommit(id);
        return ok(Map.of("retired",true,"alreadyRetired",false));
    }
    @PostMapping("/{id}/transfer-tickets") @Transactional
    public Map<String,Object> transfer(@RequestHeader(value="Authorization",required=false) String auth,@PathVariable long id,@RequestBody Transfer body){
        String note=reason(body.reason());long actor=number(api.staffAccount(auth),"id"),recipient=body.targetStaffId();
        if(recipient<=0||recipient==id)throw bad("请选择其他有效接手人员");
        var accounts=lockAccounts(List.of(actor,id,recipient));String role=actorRole(accounts.get(actor));
        var source=accounts.get(id);StaffManagementScope.requireTarget(role,String.valueOf(source.get("role")));
        if(number(source,"status")==2)throw bad("已退休账户不能再次转交工单");
        var target=accounts.get(recipient);
        var tickets=db.queryForList("SELECT id,status,member_id FROM sh_support_ticket WHERE handler_id=? AND deleted=0 AND status IN ('WAITING','PROCESSING','ESCALATED') ORDER BY id FOR UPDATE",id);
        requireRecipient(role,actor,recipient,String.valueOf(target.get("role")),number(target,"status"),tickets.stream().anyMatch(t->"ESCALATED".equals(t.get("status"))));
        if("SERVICE".equals(target.get("role"))){
            var grants=permissions.granted("SERVICE",recipient);
            if(!grants.contains("ticket:read")||!grants.contains("ticket:resolve")&&!grants.contains("ticket:escalate"))
                throw bad("接手客服须具备工单读取及解决或上报权限");
        }
        String detail="由工作人员#"+id+"转交给#"+recipient+"；"+note;
        for(var ticket:tickets){
            long ticketId=number(ticket,"id");String status=String.valueOf(ticket.get("status"));
            if(db.update("UPDATE sh_support_ticket SET handler_id=? WHERE id=? AND handler_id=? AND status=?",recipient,ticketId,id,status)!=1)throw bad("工单归属已变化，请刷新");
            db.update("INSERT INTO sh_ticket_history(ticket_id,actor_type,actor_id,action,from_status,to_status,note) VALUES (?,?,?,'TRANSFER',?,?,?)",ticketId,role,actor,status,status,detail);
            db.update("INSERT INTO sh_notice(member_id,type,title,content,biz_type,biz_id) VALUES (?,'TICKET','工单处理人员已变更',?,'TICKET',?)",number(ticket,"member_id"),"您的工单已转交给新的工作人员，处理状态保持不变。",ticketId);
        }
        if(!tickets.isEmpty())api.auditStaffLifecycle(actor,"STAFF_TRANSFER_TICKETS",id,"to="+recipient+";count="+tickets.size()+";"+note);
        return ok(Map.of("transferred",tickets.size(),"targetStaffId",recipient));
    }
    private static long number(Map<String,Object> row,String key){return ((Number)row.get(key)).longValue();}
    private static Map<String,Object> ok(Object data){return Map.of("code",0,"message","ok","data",data);}
    private static ResponseStatusException bad(String message){return new ResponseStatusException(HttpStatus.BAD_REQUEST,message);}
    private static ResponseStatusException forbidden(){return new ResponseStatusException(HttpStatus.FORBIDDEN,"管理员只能转交客服工单给其他客服或自己");}
}
