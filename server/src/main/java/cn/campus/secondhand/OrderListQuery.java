package cn.campus.secondhand;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

record OrderListQuery(String where,List<Object> arguments) {
    static OrderListQuery build(long member,int page,int size,String status,String direction){
        if(page<1||page>1_000_000||size<1||size>100||!Set.of("ALL","BUY","SELL").contains(direction)||status!=null&&!status.isBlank()&&!Set.of("PENDING_PAYMENT","PAID","SHIPPED","COMPLETED","CANCELED","REFUNDING","DISPUTED","REFUNDED").contains(status))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"订单分页或筛选无效");
        String where=" WHERE deleted=0";List<Object> arguments=new ArrayList<>();
        if("BUY".equals(direction)){where+=" AND buyer_id=?";arguments.add(member);}
        else if("SELL".equals(direction)){where+=" AND seller_id=?";arguments.add(member);}
        else{where+=" AND (buyer_id=? OR seller_id=?)";arguments.add(member);arguments.add(member);}
        if(status!=null&&!status.isBlank()){where+=" AND status=?";arguments.add(status);}
        return new OrderListQuery(where,List.copyOf(arguments));
    }
}
