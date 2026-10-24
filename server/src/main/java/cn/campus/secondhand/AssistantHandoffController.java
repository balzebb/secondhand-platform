package cn.campus.secondhand;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;

@RestController
@RequestMapping("/api")
@CrossOrigin(exposedHeaders="X-Trace-Id")
public class AssistantHandoffController {
    private final JdbcTemplate db;
    private final ApiController api;
    private final TicketMaterialController materials;
    private final TransactionTemplate transaction;
    private final ObjectMapper json;
    public AssistantHandoffController(JdbcTemplate db,ApiController api,TicketMaterialController materials,
                                      PlatformTransactionManager manager,ObjectMapper json) {
        this.db=db; this.api=api; this.materials=materials; this.transaction=new TransactionTemplate(manager); this.json=json;
    }
    @PostMapping("/assistant/handoff")
    public Map<String,Object> transfer(@RequestHeader(value="Authorization",required=false) String auth,
                                      @RequestBody Map<String,Object> body,HttpServletRequest request,HttpServletResponse response) {
        String trace=UUID.randomUUID().toString(); response.setHeader("X-Trace-Id",trace);
        long member=api.authenticatedMember(auth);
        String args="";
        try {
            if(!Boolean.TRUE.equals(body.get("confirmed"))) throw bad("请先核对并确认转人工");
            String key=text(body,"requestId",64,true), question=text(body,"question",1000,true);
            String subject=text(body,"subject",120,false), content=text(body,"content",1000,false);
            String reason=text(body,"reason",120,false), evidence=text(body,"evidenceSummary",200,false), attempted=text(body,"attemptedSolutions",200,false);
            Long order=id(body,"orderId"), ticket=id(body,"ticketId");
            List<Map<String,String>> dialogue=dialogue(body.get("messages"));
            Map<String,Object> canonical=new TreeMap<>();
            canonical.put("question",question); canonical.put("subject",subject); canonical.put("content",content);
            canonical.put("reason",reason); canonical.put("evidence",evidence); canonical.put("attempted",attempted);
            canonical.put("order",order); canonical.put("ticket",ticket); canonical.put("messages",dialogue);
            String fingerprint=hash(encode(canonical));
            String summary=summary(question,reason,evidence,attempted,dialogue);
            args="orderId="+order+";ticketId="+ticket+";turns="+dialogue.size();
            Map<String,Object> result=transaction.execute(status -> {
                if(db.queryForList("SELECT id FROM sh_member WHERE id=? AND status=0 AND deleted=0 FOR UPDATE",member).isEmpty()) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"账户已停用");
                List<Map<String,Object>> old=db.queryForList("SELECT fingerprint,ticket_id,summary,trace_id FROM sh_assistant_handoff WHERE member_id=? AND request_id=? FOR UPDATE",member,key);
                if(!old.isEmpty()) {
                    if(!fingerprint.equals(old.get(0).get("fingerprint"))) throw bad("相同幂等键不能用于不同转接内容");
                    return result(old.get(0));
                }
                if(order!=null&&db.queryForList("SELECT id FROM sh_trade_order WHERE id=? AND deleted=0 AND (buyer_id=? OR seller_id=?)",order,member,member).isEmpty()) throw missing();
                long target;
                if(ticket!=null) {
                    List<Map<String,Object>> owned=db.queryForList("SELECT order_id FROM sh_support_ticket WHERE id=? AND member_id=? AND deleted=0 FOR UPDATE",ticket,member);
                    if(owned.isEmpty()) throw missing();
                    if(order!=null&&!order.equals(owned.get(0).get("order_id"))) throw bad("关联订单与工单不匹配");
                    target=ticket;
                } else {
                    Map<String,Object> initial=new LinkedHashMap<>();
                    initial.put("subject",subject.isBlank()?"转人工："+excerpt(question,80):subject);
                    initial.put("content",content.isBlank()?question:content);
                    if(order!=null) initial.put("orderId",order);
                    Map<?,?> created=(Map<?,?>)api.ticket(auth,initial).get("data");
                    target=((Number)created.get("id")).longValue();
                }
                var priority=api.recommendTicketPriority(target,subject,question+"\n"+content);
                String savedSummary=priority.isEmpty()?summary:excerpt(summary,680)+"\n保存优先级："+priority.get("priority")+"；规则建议："+priority.get("suggestedPriority")+"；理由："+priority.get("reason")+(Boolean.TRUE.equals(priority.get("manuallyAdjusted"))?"；已保留人工调整，规则不覆盖人工决定":"");
                materials.append(auth,target,Map.of("content",savedSummary,"requestId","handoff-"+hash(key).substring(0,48)),request);
                db.update("INSERT INTO sh_assistant_handoff(member_id,request_id,fingerprint,ticket_id,summary,dialogue,trace_id) VALUES (?,?,?,?,?,?,?)",member,key,fingerprint,target,savedSummary,encode(dialogue),trace);
                db.update("INSERT INTO sh_audit_log(actor_type,actor_id,action,biz_type,biz_id,detail) VALUES ('MEMBER',?,'ASSISTANT_HANDOFF','TICKET',?,?)",member,target,"trace="+trace+";turns="+dialogue.size()+";ip="+request.getRemoteAddr());
                return Map.of("ticketId",target,"summary",savedSummary,"handoffTraceId",trace,"answer","已转人工，工单及对话摘要已保存。处理人员将继续跟进。");
            });
            log(trace,member,"SUCCESS",args,request);
            Map<String,Object> data=new LinkedHashMap<>(Objects.requireNonNull(result)); data.put("traceId",trace);
            return ok(data);
        } catch(ResponseStatusException error) {
            log(trace,member,error.getStatusCode().value()==404?"DENIED_OBJECT":"REJECTED",args,request);
            throw error;
        }
    }
    @GetMapping("/tickets/{id}/handoffs")
    public Map<String,Object> mine(@RequestHeader(value="Authorization",required=false) String auth,@PathVariable long id) {
        materials.mine(auth,id);
        return ok(records(id));
    }
    @GetMapping("/admin/tickets/{id}/handoffs")
    public Map<String,Object> staff(@RequestHeader(value="Authorization",required=false) String auth,@PathVariable long id) {
        materials.staff(auth,id);
        return ok(records(id));
    }
    private List<Map<String,Object>> records(long ticket) {return db.queryForList("SELECT id,summary,dialogue,trace_id,create_time FROM sh_assistant_handoff WHERE ticket_id=? ORDER BY id",ticket);}
    private static Map<String,Object> result(Map<String,Object> row) {return Map.of("ticketId",row.get("ticket_id"),"summary",row.get("summary"),"handoffTraceId",row.get("trace_id"),"answer","此前的转人工已成功，返回原工单，不重复创建。");}
    private void log(String trace,long member,String result,String args,HttpServletRequest request) {
        db.update("INSERT INTO sh_assistant_invocation(trace_id,member_id,tool,result,argument_summary,remote_ip) VALUES (?,?,'transferToHuman',?,?,?)",trace,member,result,args,request.getRemoteAddr());
    }
    private static List<Map<String,String>> dialogue(Object value) {
        if(value==null) return List.of();
        if(!(value instanceof List<?> messages)||messages.size()>12) throw bad("对话最多 12 条");
        List<Map<String,String>> result=new ArrayList<>();
        for(Object message:messages) {
            if(!(message instanceof Map<?,?> item)) throw bad("对话格式无效");
            String role=Objects.toString(item.get("role"),""), content=Objects.toString(item.get("content"),"").trim();
            if(!Set.of("USER","ASSISTANT").contains(role)||content.isBlank()||content.length()>1000) throw bad("对话角色或内容无效");
            Map<String,String> normalized=new TreeMap<>(); normalized.put("role",role); normalized.put("content",content);
            result.add(normalized);
        }
        return List.copyOf(result);
    }
    private static String summary(String question,String reason,String evidence,String attempted,List<Map<String,String>> messages) {
        StringBuilder value=new StringBuilder("本地规则转接摘要；对话及材料由客户端提供，尚未经核实，摘录不构成审批或处罚依据。\n");
        value.append("转接原因：").append(reason.isBlank()?"用户确认转人工":reason).append("\n当前诉求：").append(excerpt(question,160));
        value.append("\n证据摘要：").append(evidence.isBlank()?"未提供，请客服核实":excerpt(evidence,100));
        value.append("\n已尝试方案：").append(attempted.isBlank()?"未提供，不推断已执行操作":excerpt(attempted,100));
        value.append("\n最近对话摘录：");
        for(var message:messages.subList(Math.max(0,messages.size()-6),messages.size())) value.append("\n").append(message.get("role").equals("USER")?"用户：":"助手建议：").append(excerpt(message.get("content"),65));
        return excerpt(value.toString(),990);
    }
    private String encode(Object value) {try {return json.writeValueAsString(value);} catch(JsonProcessingException error) {throw bad("无法处理对话格式");}}
    private static String hash(String value) {try {return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));} catch(NoSuchAlgorithmException error) {throw new IllegalStateException(error);}}
    private static String excerpt(String value,int max) {return value.length()<=max?value:value.substring(0,max)+"（摘录）";}
    private static String text(Map<String,Object> body,String key,int max,boolean required) {
        String value=Objects.toString(body.get(key),"").trim();
        if(value.length()>max||required&&value.isBlank()) throw bad(key+"为空或长度超限"); return value;
    }
    private static Long id(Map<String,Object> body,String key) {
        if(body.get(key)==null) return null;
        try {long value=Long.parseLong(String.valueOf(body.get(key)));if(value>0)return value;} catch(NumberFormatException ignored) { }
        throw bad(key+"无效");
    }
    private static ResponseStatusException bad(String message) {return new ResponseStatusException(HttpStatus.BAD_REQUEST,message);}
    private static ResponseStatusException missing() {return new ResponseStatusException(HttpStatus.NOT_FOUND,"记录不存在或无权访问");}
    private static Map<String,Object> ok(Object data) {return Map.of("code",0,"message","ok","data",data);}
}
