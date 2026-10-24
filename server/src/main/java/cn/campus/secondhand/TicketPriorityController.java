package cn.campus.secondhand;

import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/admin/tickets")
public class TicketPriorityController {
    private final ApiController api;
    private final JdbcTemplate db;
    private final StaffPermissionService permissions;
    public TicketPriorityController(ApiController api,JdbcTemplate db,StaffPermissionService permissions){this.api=api;this.db=db;this.permissions=permissions;}
    public record Update(String priority,String reason){}
    @PostMapping("/{id}/priority") @Transactional(isolation=Isolation.READ_COMMITTED)
    public Map<String,Object> adjust(@RequestHeader(value="Authorization",required=false) String auth,@PathVariable long id,@RequestBody Update body){
        var actor=api.lockedStaffAccount(auth);String role=String.valueOf(actor.get("role"));long actorId=((Number)actor.get("id")).longValue();
        permissions.require(role,actorId,"ticket:resolve");
        if(!permissions.personalEnabled())throw new ResponseStatusException(HttpStatus.CONFLICT,"当前版本尚未启用工单优先级");
        String priority=TicketPriorityPolicy.checked(body.priority()),reason=StaffLifecycleController.reason(body.reason());
        var tickets=db.queryForList("SELECT id,status,handler_id FROM sh_support_ticket WHERE id=? AND deleted=0 FOR UPDATE",id);
        if(tickets.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND,"工单不存在");
        var ticket=tickets.get(0);TicketPriorityPolicy.scope(role,actorId,ticket);
        var rows=db.queryForList("SELECT priority,manually_adjusted FROM sh_ticket_priority WHERE ticket_id=? FOR UPDATE",id);
        if(rows.size()!=1)throw new ResponseStatusException(HttpStatus.CONFLICT,"优先级配置缺失，请检查迁移");
        var row=rows.get(0);String old=String.valueOf(row.get("priority"));
        if(priority.equals(old)&&((Number)row.get("manually_adjusted")).intValue()!=0)return ok(Map.of("priority",priority,"alreadyAdjusted",true));
        db.update("UPDATE sh_ticket_priority SET priority=?,manually_adjusted=1,updated_by=? WHERE ticket_id=?",priority,actorId,id);
        String detail="old="+old+";new="+priority+";reason="+reason,status=String.valueOf(ticket.get("status"));
        db.update("INSERT INTO sh_ticket_history(ticket_id,actor_type,actor_id,action,from_status,to_status,note) VALUES (?,?,?,'PRIORITY_UPDATE',?,?,?)",id,role,actorId,status,status,detail);
        api.auditTicketPriority(role,actorId,id,detail);
        return ok(Map.of("priority",priority,"alreadyAdjusted",false));
    }
    private static Map<String,Object> ok(Object data){return Map.of("code",0,"message","ok","data",data);}
}
