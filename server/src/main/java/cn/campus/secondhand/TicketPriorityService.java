package cn.campus.secondhand;

import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

@Service
public class TicketPriorityService {
    private final JdbcTemplate db;
    private final StaffPermissionService permissions;
    public TicketPriorityService(JdbcTemplate db,StaffPermissionService permissions){this.db=db;this.permissions=permissions;}
    boolean enabled(){return permissions.personalEnabled();}
    TicketPriorityPolicy.Advice advice(String subject,String content,Long orderId){
        String status=null;
        if(orderId!=null){var rows=db.queryForList("SELECT status FROM sh_trade_order WHERE id=? AND deleted=0",orderId);if(!rows.isEmpty())status=String.valueOf(rows.get(0).get("status"));}
        return TicketPriorityPolicy.suggest(subject,content,status);
    }
    void initialize(long ticketId,String subject,String content,Long orderId){
        if(!enabled())return;
        var advice=advice(subject,content,orderId);
        db.update("INSERT INTO sh_ticket_priority(ticket_id,priority,suggested_priority,suggestion_reason) VALUES (?,?,?,?)",ticketId,advice.priority(),advice.priority(),advice.reason());
    }
    Map<String,Object> recommendExisting(long ticketId,String subject,String content){
        if(!enabled())return Map.of();
        var tickets=db.queryForList("SELECT order_id FROM sh_support_ticket WHERE id=? AND deleted=0 FOR UPDATE",ticketId);
        if(tickets.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND,"工单不存在");
        Object related=tickets.get(0).get("order_id");var advice=advice(subject,content,related==null?null:((Number)related).longValue());
        var rows=db.queryForList("SELECT priority,suggested_priority,suggestion_reason,manually_adjusted FROM sh_ticket_priority WHERE ticket_id=? FOR UPDATE",ticketId);
        if(rows.size()!=1)throw new ResponseStatusException(HttpStatus.CONFLICT,"优先级配置缺失，请检查迁移");
        var row=rows.get(0);boolean manual=((Number)row.get("manually_adjusted")).intValue()!=0;
        if(!advice.priority().equals(row.get("suggested_priority"))||!advice.reason().equals(row.get("suggestion_reason"))){
            db.update("UPDATE sh_ticket_priority SET priority=CASE WHEN manually_adjusted=0 THEN ? ELSE priority END,suggested_priority=?,suggestion_reason=?,update_time=CASE WHEN manually_adjusted=1 THEN update_time ELSE CURRENT_TIMESTAMP END WHERE ticket_id=?",advice.priority(),advice.priority(),advice.reason(),ticketId);
        }
        return Map.of("priority",manual?row.get("priority"):advice.priority(),"suggestedPriority",advice.priority(),"reason",advice.reason(),"manuallyAdjusted",manual);
    }
}
