package cn.campus.secondhand;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.util.*;

@RestController
@RequestMapping("/api")
@CrossOrigin
public class TicketMaterialController {
    private final JdbcTemplate db;
    private final ApiController api;
    public TicketMaterialController(JdbcTemplate db,ApiController api) {
        this.db=db; this.api=api;
    }
    @GetMapping("/tickets/{id}/materials")
    public Map<String,Object> mine(@RequestHeader(value="Authorization",required=false) String auth,@PathVariable long id) {
        owned(id,api.authenticatedMember(auth),false);
        return ok(materials(id));
    }
    @GetMapping("/admin/tickets/{id}/materials")
    public Map<String,Object> staff(@RequestHeader(value="Authorization",required=false) String auth,@PathVariable long id) {
        Map<String,Object> account=api.staffAccount(auth);
        List<Map<String,Object>> rows=db.queryForList("SELECT handler_id,status FROM sh_support_ticket WHERE id=? AND deleted=0",id);
        if(rows.isEmpty()) throw missing();
        if("SERVICE".equals(account.get("role"))&&!Objects.equals(account.get("id"),rows.get(0).get("handler_id"))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,"仅受理本工单的客服可查看补充材料");
        }
        return ok(materials(id));
    }
    @PostMapping("/tickets/{id}/materials") @Transactional(isolation=Isolation.READ_COMMITTED)
    public Map<String,Object> append(@RequestHeader(value="Authorization",required=false) String auth,@PathVariable long id,
                                    @RequestBody Map<String,Object> body,HttpServletRequest request) {
        long member=api.authenticatedMember(auth);
        String content=required(body,"content",1000), key=required(body,"requestId",64);
        Map<String,Object> ticket=owned(id,member,true);
        List<Map<String,Object>> old=db.queryForList("SELECT id,ticket_id,content,create_time FROM sh_ticket_material WHERE ticket_id=? AND member_id=? AND request_id=? FOR UPDATE",id,member,key);
        if(!old.isEmpty()) {
            if(!content.equals(old.get(0).get("content"))) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"相同幂等键不能提交不同材料");
            return ok(old.get(0));
        }
        String status=String.valueOf(ticket.get("status"));
        if(!Set.of("WAITING","PROCESSING","ESCALATED").contains(status)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"工单已解决或关闭，不能追加材料");
        db.update("INSERT INTO sh_ticket_material(ticket_id,member_id,request_id,content) VALUES (?,?,?,?)",id,member,key,content);
        db.update("INSERT INTO sh_ticket_history(ticket_id,actor_type,actor_id,action,from_status,to_status,note) VALUES (?,'MEMBER',?,'APPEND_MATERIAL',?,?,?)",id,member,status,status,content);
        db.update("INSERT INTO sh_audit_log(actor_type,actor_id,action,biz_type,biz_id,detail) VALUES ('MEMBER',?,'TICKET_APPEND_MATERIAL','TICKET',?,?)",member,id,"length="+content.length()+";requestId="+key+";ip="+request.getRemoteAddr());
        return ok(db.queryForMap("SELECT id,ticket_id,content,create_time FROM sh_ticket_material WHERE ticket_id=? AND member_id=? AND request_id=?",id,member,key));
    }
    private Map<String,Object> owned(long id,long member,boolean lock) {
        List<Map<String,Object>> rows=db.queryForList("SELECT id,status FROM sh_support_ticket WHERE id=? AND member_id=? AND deleted=0"+(lock?" FOR UPDATE":""),id,member);
        if(rows.isEmpty()) throw missing();
        return rows.get(0);
    }
    private List<Map<String,Object>> materials(long id) {return db.queryForList("SELECT id,ticket_id,content,create_time FROM sh_ticket_material WHERE ticket_id=? ORDER BY id",id);}
    private static String required(Map<String,Object> body,String key,int max) {
        String value=Objects.toString(body.get(key),"").trim();
        if(value.isBlank()||value.length()>max) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,key+"为空或长度超限");
        return value;
    }
    private static ResponseStatusException missing() {return new ResponseStatusException(HttpStatus.NOT_FOUND,"记录不存在或无权访问");}
    private static Map<String,Object> ok(Object data) {return Map.of("code",0,"message","ok","data",data);}
}
