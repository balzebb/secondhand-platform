package cn.campus.secondhand;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.*;
import java.util.regex.Pattern;

@RestController
@RequestMapping("/api/assistant")
@CrossOrigin(exposedHeaders="X-Trace-Id")
public class AssistantController {
    private static final Set<String> TOOLS=Set.of("queryMyOrder","queryMyRefund","createTicket","appendTicketMessage","transferToHuman");
    private final JdbcTemplate db;
    private final ApiController api;
    private final TicketMaterialController material;
    private final AssistantHandoffController handoff;

    public AssistantController(JdbcTemplate db,ApiController api,TicketMaterialController material,AssistantHandoffController handoff) {
        this.db=db; this.api=api; this.material=material; this.handoff=handoff;
    }

    @PostMapping("/ask")
    public Map<String,Object> ask(@RequestHeader(value="Authorization",required=false) String auth,
                                  @RequestBody Map<String,Object> body,HttpServletRequest request,HttpServletResponse response) {
        String trace=UUID.randomUUID().toString();
        response.setHeader("X-Trace-Id",trace);
        Long member=auth==null||auth.isBlank()?null:api.authenticatedMember(auth);
        String question=text(body,"question",1000,true);
        String requested=text(body,"tool",64,false);
        String tool=requested.isBlank()?intent(question):requested;
        String args="questionLength="+question.length();
        try {
            if(!requested.isBlank()&&!TOOLS.contains(requested)) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN,"工具未开放；助手不能审批、支付、处罚或变更权限，请联系人工客服");
            }
            if("transferToHuman".equals(tool)&&member!=null) return handoff.transfer(auth,body,request,response);
            if("FAQ".equals(tool)||member==null) {
                Map<String,Object> faq=api.askFaq(Map.of("question",question.substring(0,Math.min(200,question.length()))));
                Map<String,Object> data=new LinkedHashMap<>();
                ((Map<?,?>)faq.get("data")).forEach((key,value)->data.put(String.valueOf(key),value));
                if(member!=null&&"FAQ".equals(tool)&&Boolean.FALSE.equals(data.get("matched"))) {
                    data.put("suggestHandoff",true);
                    data.put("intent","FAQ");
                    data.put("traceId",trace); data.put("mode","LOCAL_RULES");
                    log(trace,member,"FAQ","NO_MATCH",args,request);
                    return ok(data);
                }
                if(member==null&&!"FAQ".equals(tool)) data.put("answer","登录后才能查询本人业务或生成工单草稿。助手不提供其他用户的数据。");
                data.put("intent",member==null&&!"FAQ".equals(tool)?"LOGIN_REQUIRED":"FAQ");
                data.put("traceId",trace); data.put("mode","LOCAL_RULES");
                log(trace,member,tool,member==null&&!"FAQ".equals(tool)?"LOGIN_REQUIRED":"SUCCESS",args,request);
                return ok(data);
            }
            Map<String,Object> data=new LinkedHashMap<>();
            data.put("traceId",trace); data.put("mode","LOCAL_RULES"); data.put("intent",tool);
            if("appendTicketMessage".equals(tool)) {
                Long ticket=id(body,"ticketId",question,"工单");
                if(ticket==null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"必须指定本人工单");
                args+=";ticketId="+ticket;
                data.put("material",material.append(auth,ticket,body,request).get("data"));
                data.put("answer","补充材料已保存，可在工单处理历史中查看。");
            } else if("queryMyOrder".equals(tool)) {
                Long id=id(body,"orderId",question,"订单"); args+=";orderId="+id;
                List<Map<String,Object>> rows=id==null
                    ?db.queryForList("SELECT id,order_no,amount,status,create_time FROM sh_trade_order WHERE deleted=0 AND (buyer_id=? OR seller_id=?) ORDER BY id DESC LIMIT 20",member,member)
                    :db.queryForList("SELECT id,order_no,amount,status,create_time FROM sh_trade_order WHERE id=? AND deleted=0 AND (buyer_id=? OR seller_id=?)",id,member,member);
                if(id!=null&&rows.isEmpty()) throw unavailable();
                data.put("records",rows); data.put("answer",describeOrders(rows));
            } else if("queryMyRefund".equals(tool)) {
                Long id=id(body,"refundId",question,"退款"); args+=";refundId="+id;
                String sql="SELECT r.id,r.order_id,r.status,r.create_time FROM sh_refund_request r JOIN sh_trade_order o ON o.id=r.order_id WHERE r.deleted=0 AND o.deleted=0 AND (o.buyer_id=? OR o.seller_id=?)";
                List<Map<String,Object>> rows=id==null?db.queryForList(sql+" ORDER BY r.id DESC LIMIT 20",member,member):db.queryForList(sql+" AND r.id=?",member,member,id);
                if(id!=null&&rows.isEmpty()) throw unavailable();
                data.put("records",rows); data.put("answer",describeRefunds(rows));
            } else {
                Long order=id(body,"orderId",question,"订单"); args+=";orderId="+order;
                if(order!=null&&db.queryForList("SELECT id FROM sh_trade_order WHERE id=? AND deleted=0 AND (buyer_id=? OR seller_id=?)",order,member,member).isEmpty()) throw unavailable();
                String category=question.contains("退款")?"退款售后":question.contains("举报")||question.contains("处罚")?"治理申诉":question.contains("订单")?"订单交易":"其他咨询";
                String reason=question.contains("人工")?"用户要求人工":question.contains("审批")||question.contains("处罚")?"需要人工业务决策":"规则未能可靠解答";
                String evidence=text(body,"evidenceSummary",200,false);
                String attempted=text(body,"attemptedSolutions",200,false);
                String content="问题类型："+category+"\n用户诉求："+question.substring(0,Math.min(400,question.length()))
                    +"\n关联订单："+(order==null?"未提供":order)+"\n用户提供的证据摘要："+(evidence.isBlank()?"未提供":evidence)
                    +"\n用户提供的已尝试方案："+(attempted.isBlank()?"未提供":attempted)+"\n转人工原因："+reason+"\n说明：本地规则整理，用户材料尚未经核实。";
                Map<String,Object> draft=new LinkedHashMap<>(); draft.put("subject",category+"："+question.substring(0,Math.min(50,question.length()))); draft.put("content",content);
                if(order!=null) draft.put("orderId",order);
                var priority=api.priorityAdvice(String.valueOf(draft.get("subject")),question,order);
                draft.put("priority",priority.priority());draft.put("priorityReason",priority.reason());
                data.put("draft",draft); data.put("handoffReason",reason);
                data.put("answer","已整理工单草稿和转人工摘要，请核对后提交。当前尚未创建工单，也未执行任何审批或处罚。");
            }
            log(trace,member,tool,"SUCCESS",args,request);
            return ok(data);
        } catch(ResponseStatusException error) {
            log(trace,member,tool,error.getStatusCode().value()==404?"DENIED_OBJECT":"REJECTED",args,request);
            throw error;
        }
    }

    private static String intent(String question) {
        if(question.contains("人工")||question.contains("工单")||question.contains("审批")||question.contains("处罚")) return "createTicket";
        boolean query=question.matches("(?s).*(查询|查看|进度|状态|我的|#[0-9]+).*");
        if(query&&question.contains("退款")) return "queryMyRefund";
        if(query&&question.contains("订单")) return "queryMyOrder";
        if(question.matches("(?s).*(如何|怎么|怎样|流程|规则|付款|发货|收货|退款).*")) return "FAQ";
        return "createTicket";
    }
    private static Long id(Map<String,Object> body,String key,String question,String label) {
        Object value=body.get(key);
        if(value==null) {
            var match=Pattern.compile(label+"\\s*(?:编号\\s*)?#?\\s*([0-9]+)").matcher(question);
            if(!match.find()) return null;
            value=match.group(1);
        }
        try {long id=Long.parseLong(String.valueOf(value)); if(id>0) return id;} catch(NumberFormatException ignored) { }
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST,key+"无效");
    }
    private static String describeOrders(List<Map<String,Object>> rows) {
        if(rows.isEmpty()) return "没有找到你的订单。";
        StringJoiner answer=new StringJoiner("；","本人订单（最多 20 条）：","");
        for(var row:rows) answer.add("订单 #"+row.get("id")+" · "+state(row.get("status"))+" · ¥"+row.get("amount"));
        return answer.toString();
    }
    private static String describeRefunds(List<Map<String,Object>> rows) {
        if(rows.isEmpty()) return "没有找到你的退款记录。";
        StringJoiner answer=new StringJoiner("；","本人交易相关退款（最多 20 条）：","");
        for(var row:rows) answer.add("退款 #"+row.get("id")+" / 订单 #"+row.get("order_id")+" · "+state(row.get("status")));
        return answer.toString();
    }
    private static String state(Object status) {
        return switch(String.valueOf(status)) {
            case "PENDING_PAYMENT" -> "待付款"; case "PAID" -> "已付款"; case "SHIPPED" -> "已发货";
            case "COMPLETED" -> "已成交"; case "CANCELED" -> "已取消"; case "REFUNDING" -> "退款中";
            case "REFUNDED" -> "已退款"; case "DISPUTED" -> "争议处理中"; case "PENDING_SELLER" -> "等待卖家响应";
            case "UNDER_SERVICE_REVIEW" -> "客服处理中"; case "PENDING_ADMIN_DECISION" -> "等待管理员终审";
            case "APPROVED" -> "已批准"; case "REJECTED" -> "已拒绝"; default -> String.valueOf(status);
        };
    }
    private void log(String trace,Long member,String tool,String result,String args,HttpServletRequest request) {
        db.update("INSERT INTO sh_assistant_invocation(trace_id,member_id,tool,result,argument_summary,remote_ip) VALUES (?,?,?,?,?,?)",trace,member,tool,result,args,request.getRemoteAddr());
    }
    private static String text(Map<String,Object> body,String key,int max,boolean required) {
        String value=Objects.toString(body.get(key),"").trim();
        if(value.length()>max||required&&value.isBlank()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,key+"为空或长度超限");
        return value;
    }
    private static ResponseStatusException unavailable() {return new ResponseStatusException(HttpStatus.NOT_FOUND,"记录不存在或无权访问");}
    private static Map<String,Object> ok(Object data) {return Map.of("code",0,"message","ok","data",data);}
}
