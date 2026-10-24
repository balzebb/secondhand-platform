package cn.campus.secondhand;

import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

final class TicketPriorityPolicy {
    record Advice(String priority,String reason){}
    static Advice suggest(String subject,String content,String orderStatus){
        if(Set.of("DISPUTED","REFUNDING").contains(Objects.toString(orderStatus,"")))return new Advice("HIGH","关联订单实际处于争议或退款处理状态，建议优先核实");
        String text=Objects.toString(subject,"")+"\n"+Objects.toString(content,"");
        for(String keyword:List.of("盗号","账号安全","密码泄露","无法登录"))if(text.contains(keyword))return new Advice("HIGH","用户诉求涉及账号安全关键词“"+keyword+"”，材料尚未经核实，建议优先排查");
        for(String keyword:List.of("退款","争议","被骗","扣款异常"))if(text.contains(keyword))return new Advice("HIGH","用户诉求涉及交易风险关键词“"+keyword+"”，材料尚未经核实，建议优先核实");
        for(String keyword:List.of("如何","流程","规则","使用咨询","FAQ"))if(text.contains(keyword))return new Advice("LOW","诉求包含使用或流程咨询关键词“"+keyword+"”，未发现规则列出的高风险信号");
        return new Advice("NORMAL","一般业务诉求，未发现规则列出的高风险信号；仍需人工核实");
    }
    static String checked(String value){if(!Set.of("LOW","NORMAL","HIGH").contains(Objects.toString(value,"")))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"优先级须为LOW、NORMAL或HIGH");return value;}
    static void scope(String role,long actor,Map<String,Object> ticket){
        String status=String.valueOf(ticket.get("status"));
        if(!Set.of("WAITING","PROCESSING","ESCALATED").contains(status))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"已终结工单不能调整优先级");
        if("SERVICE".equals(role)&&(!Objects.equals(actor,ticket.get("handler_id"))||"ESCALATED".equals(status)))throw new ResponseStatusException(HttpStatus.FORBIDDEN,"客服仅可调整本人负责且未上报的工单");
        if(!Set.of("SERVICE","ADMIN","SUPER_ADMIN").contains(role))throw new ResponseStatusException(HttpStatus.FORBIDDEN,"无工单处理权限");
    }
}
