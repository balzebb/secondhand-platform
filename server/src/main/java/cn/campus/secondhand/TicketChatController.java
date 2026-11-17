package cn.campus.secondhand;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.util.*;

@RestController
@RequestMapping("/api")
@CrossOrigin
public class TicketChatController {
    private final JdbcTemplate db;
    private final ApiController api;
    public TicketChatController(JdbcTemplate db,ApiController api) {
        this.db=db;this.api=api;
    }
    private Map<String,Object> ticket(long id,boolean lock) {
        var list=db.queryForList("SELECT * FROM sh_support_ticket WHERE id=? AND deleted=0"+(lock?" FOR UPDATE":""),id);
        if(list.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND);return list.get(0);
    }
    private Map<String,Object> staff(String auth,Map<String,Object> ticket) {
        var account=api.staffAccount(auth);
        if("SERVICE".equals(account.get("role")) && !Objects.equals(account.get("id"),ticket.get("handler_id"))) throw new ResponseStatusException(HttpStatus.FORBIDDEN,"只能访问本人受理的工单会话");
        return account;
    }
    private void member(String auth,Map<String,Object> ticket) {
        if(api.authenticatedMember(auth)!=((Number)ticket.get("member_id")).longValue())throw new ResponseStatusException(HttpStatus.NOT_FOUND);
    }
    private boolean canWrite(Map<String,Object> ticket,boolean allowEscalated) {
        return "PROCESSING".equals(ticket.get("status"))
            || (allowEscalated && "ESCALATED".equals(ticket.get("status")));
    }
    private void writable(Map<String,Object> ticket,boolean allowEscalated) {
        if(!canWrite(ticket,allowEscalated))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"当前角色或工单状态下，会话只读");
    }
    @PostMapping("/admin/tickets/{id}/chat-session") @Transactional
    public Map<String,Object> start(@RequestHeader(value="Authorization",required=false) String auth,@PathVariable long id) {
        var ticket=ticket(id,true);
        var account=staff(auth,ticket);
        writable(ticket,!"SERVICE".equals(account.get("role")));
        long actor=((Number)account.get("id")).longValue();
        int created=db.update("INSERT IGNORE INTO sh_ticket_chat_session(ticket_id,started_by) VALUES (?,?)",id,actor);
        if(created==1)db.update("INSERT INTO sh_notice(member_id,type,title,content,biz_type,biz_id,read_status) VALUES (?,'TICKET','客服会话已开启','处理人员已开启临时会话，可在工单中继续沟通。','TICKET',?,0)",ticket.get("member_id"),id);
        if(created==1)audit(String.valueOf(account.get("role")),actor,"TICKET_CHAT_START",id,"会话开启");
        return ok(true);
    }
    @GetMapping("/tickets/{id}/messages") @Transactional
    public Map<String,Object> memberMessages(@RequestHeader(value="Authorization",required=false) String auth,@PathVariable long id) {var ticket=ticket(id,true);member(auth,ticket);return messages(id,true);}
    @GetMapping("/admin/tickets/{id}/messages") @Transactional
    public Map<String,Object> staffMessages(@RequestHeader(value="Authorization",required=false) String auth,@PathVariable long id) {var ticket=ticket(id,true);staff(auth,ticket);return messages(id,false);}
    @GetMapping("/tickets/{id}/chat-session")
    public Map<String,Object> memberSession(@RequestHeader(value="Authorization",required=false) String auth,@PathVariable long id) {var ticket=ticket(id,false);member(auth,ticket);return session(ticket,id,true);}
    @GetMapping("/admin/tickets/{id}/chat-session")
    public Map<String,Object> staffSession(@RequestHeader(value="Authorization",required=false) String auth,@PathVariable long id) {var ticket=ticket(id,false);var account=staff(auth,ticket);return session(ticket,id,!"SERVICE".equals(account.get("role")));}
    private Map<String,Object> session(Map<String,Object> ticket,long id,boolean allowEscalated) {
        boolean started=!db.queryForList("SELECT ticket_id FROM sh_ticket_chat_session WHERE ticket_id=?",id).isEmpty();
        return ok(Map.of("status",ticket.get("status"),"started",started,"writable",started && canWrite(ticket,allowEscalated)));
    }
    @GetMapping("/ticket-chat/unread")
    public Map<String,Object> memberUnread(@RequestHeader(value="Authorization",required=false) String auth) {
        return ok(db.queryForList("SELECT m.ticket_id,COUNT(*) AS unread_count FROM sh_ticket_chat_message m JOIN sh_support_ticket t ON t.id=m.ticket_id WHERE t.deleted=0 AND t.member_id=? AND m.sender_type<>'MEMBER' AND m.read_status=0 GROUP BY m.ticket_id",api.authenticatedMember(auth)));
    }
    @GetMapping("/admin/tickets/unread")
    public Map<String,Object> staffUnread(@RequestHeader(value="Authorization",required=false) String auth) {
        var actor=api.staffAccount(auth);
        String sql="SELECT m.ticket_id,COUNT(*) AS unread_count FROM sh_ticket_chat_message m JOIN sh_support_ticket t ON t.id=m.ticket_id WHERE t.deleted=0 AND m.sender_type='MEMBER' AND m.read_status=0";
        return ok("SERVICE".equals(actor.get("role"))?db.queryForList(sql+" AND t.handler_id=? GROUP BY m.ticket_id",actor.get("id")):db.queryForList(sql+" GROUP BY m.ticket_id"));
    }
    private Map<String,Object> messages(long id,boolean member) {
        db.update("UPDATE sh_ticket_chat_message SET read_status=1 WHERE ticket_id=? AND "+(member?"sender_type<>'MEMBER'":"sender_type='MEMBER'"),id);
        return ok(db.queryForList("SELECT * FROM sh_ticket_chat_message WHERE ticket_id=? ORDER BY id",id));
    }
    @PostMapping("/tickets/{id}/messages") @Transactional
    public Map<String,Object> memberSend(@RequestHeader(value="Authorization",required=false) String auth,@PathVariable long id,@RequestBody Map<String,Object> body) {
        var ticket=ticket(id,true);member(auth,ticket);return send(ticket,id,"MEMBER",api.authenticatedMember(auth),body,true);
    }
    @PostMapping("/admin/tickets/{id}/messages") @Transactional
    public Map<String,Object> staffSend(@RequestHeader(value="Authorization",required=false) String auth,@PathVariable long id,@RequestBody Map<String,Object> body) {
        var ticket=ticket(id,true);var account=staff(auth,ticket);String role=String.valueOf(account.get("role"));return send(ticket,id,role,((Number)account.get("id")).longValue(),body,!"SERVICE".equals(role));
    }
    private Map<String,Object> send(Map<String,Object> ticket,long id,String type,long sender,Map<String,Object> body,boolean allowEscalated) {
        String content=String.valueOf(body.getOrDefault("content","")).trim();
        if(content.isBlank() || content.length()>1000)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"消息须为 1 至 1000 字");
        String requestId=String.valueOf(body.getOrDefault("requestId",UUID.randomUUID().toString())).trim();
        if(requestId.isBlank() || requestId.length()>64)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"消息请求标识无效");
        var existing=db.queryForList("SELECT content FROM sh_ticket_chat_message WHERE ticket_id=? AND sender_type=? AND sender_id=? AND request_id=? FOR UPDATE",id,type,sender,requestId);
        if(!existing.isEmpty()) {
            if(!content.equals(existing.get(0).get("content")))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"同一请求标识不能用于不同内容");
            return ok(true);
        }
        writable(ticket,allowEscalated);
        if(db.queryForList("SELECT ticket_id FROM sh_ticket_chat_session WHERE ticket_id=?",id).isEmpty())throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"客服尚未开启临时会话");
        db.update("INSERT INTO sh_ticket_chat_message(ticket_id,sender_type,sender_id,content,request_id) VALUES (?,?,?,?,?)",id,type,sender,content,requestId);
        audit(type,sender,"TICKET_CHAT_SEND",id,"request="+requestId+";length="+content.length());
        if(!"MEMBER".equals(type))db.update("INSERT INTO sh_notice(member_id,type,title,content,biz_type,biz_id,read_status) VALUES (?,'TICKET','客服有新回复','工单会话中有新消息，请查看。','TICKET',?,0)",ticket.get("member_id"),id);
        return ok(true);
    }
    private void audit(String type,long actor,String action,long ticket,String detail) {
        db.update("INSERT INTO sh_audit_log(actor_type,actor_id,action,biz_type,biz_id,detail) VALUES (?,?,?,'TICKET',?,?)",type,actor,action,ticket,detail);
    }
    private Map<String,Object> ok(Object data){return Map.of("code",0,"message","ok","data",data);}
}
