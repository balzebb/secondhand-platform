package cn.campus.secondhand;

import java.math.BigDecimal;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/orders")
@CrossOrigin
public class TradeCompletionController {
    private final ApiController api;
    private final JdbcTemplate db;
    private final StaffPermissionService permissions;
    public TradeCompletionController(ApiController api,JdbcTemplate db,StaffPermissionService permissions){this.api=api;this.db=db;this.permissions=permissions;}
    private void enabled(){if(!permissions.personalEnabled())throw new ResponseStatusException(HttpStatus.CONFLICT,"当前版本尚未启用接单与评价");}
    private Map<String,Object> order(long id,long member,boolean lock){
        var rows=db.queryForList("SELECT id,buyer_id,seller_id,status FROM sh_trade_order WHERE id=? AND deleted=0 AND (buyer_id=? OR seller_id=?)"+(lock?" FOR UPDATE":""),id,member,member);
        if(rows.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND,"订单不存在或无权访问");
        return rows.get(0);
    }
    @GetMapping("/completion-features")
    public Map<String,Object> features(@RequestHeader(value="Authorization",required=false) String auth){api.authenticatedMember(auth);return ok(Map.of("sellerConfirmation",permissions.personalEnabled(),"orderReviews",permissions.personalEnabled()));}
    @GetMapping("/completion-summary") @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Map<String,Object> summary(@RequestHeader(value="Authorization",required=false) String auth,@RequestParam List<Long> orderIds){
        enabled();long member=api.authenticatedMember(auth);
        if(orderIds.isEmpty()||orderIds.size()>100||orderIds.stream().anyMatch(id->id==null||id<=0)||new HashSet<>(orderIds).size()!=orderIds.size())throw bad("订单清单无效");
        String marks=String.join(",",Collections.nCopies(orderIds.size(),"?"));
        var args=new ArrayList<Object>(orderIds);args.add(member);args.add(member);
        var owned=db.queryForList("SELECT id,status FROM sh_trade_order WHERE id IN ("+marks+") AND deleted=0 AND (buyer_id=? OR seller_id=?)",args.toArray());
        if(owned.size()!=orderIds.size())throw new ResponseStatusException(HttpStatus.NOT_FOUND,"订单不存在或无权访问");
        var records=db.queryForList("SELECT order_id,required,confirmed_at FROM sh_order_confirmation WHERE order_id IN ("+marks+")",orderIds.toArray());
        if(records.size()!=owned.size())throw new ResponseStatusException(HttpStatus.CONFLICT,"订单确认配置缺失，请联系管理员");
        var reviewArgs=new ArrayList<Object>(orderIds);reviewArgs.add(member);
        Set<Long> reviewed=new HashSet<>(db.queryForList("SELECT order_id FROM sh_order_review WHERE order_id IN ("+marks+") AND author_id=?",Long.class,reviewArgs.toArray()));
        var completed=new HashSet<Long>();for(var row:owned)if("COMPLETED".equals(row.get("status")))completed.add(((Number)row.get("id")).longValue());
        for(var row:records){long id=((Number)row.get("order_id")).longValue();row.put("reviewed",reviewed.contains(id));row.put("can_review",completed.contains(id)&&!reviewed.contains(id));}
        return ok(records);
    }
    @PostMapping("/{id}/seller-confirm") @Transactional(isolation=Isolation.READ_COMMITTED)
    public Map<String,Object> confirm(@RequestHeader(value="Authorization",required=false) String auth,@PathVariable long id){
        enabled();long member=api.authenticatedMember(auth);var order=order(id,member,true);
        if(((Number)order.get("seller_id")).longValue()!=member)throw new ResponseStatusException(HttpStatus.FORBIDDEN,"仅卖家可以确认接单");
        if(!"PAID".equals(order.get("status")))throw bad("仅已支付且无退款争议的订单可确认接单");
        if(!db.queryForList("SELECT id FROM sh_refund_request WHERE order_id=? AND deleted=0 AND status NOT IN ('APPROVED','REJECTED') ORDER BY id FOR UPDATE",id).isEmpty())throw bad("退款处理中不能确认接单");
        var confirmations=db.queryForList("SELECT seller_id,confirmed_at FROM sh_order_confirmation WHERE order_id=? FOR UPDATE",id);
        if(confirmations.size()!=1||((Number)confirmations.get(0).get("seller_id")).longValue()!=member)throw new ResponseStatusException(HttpStatus.CONFLICT,"订单确认配置无效，请联系管理员");
        if(confirmations.get(0).get("confirmed_at")!=null)return ok(Map.of("confirmed",true,"alreadyConfirmed",true));
        db.update("UPDATE sh_order_confirmation SET confirmed_at=CURRENT_TIMESTAMP WHERE order_id=?",id);
        api.recordSellerConfirmation(id,member,((Number)order.get("buyer_id")).longValue());
        return ok(Map.of("confirmed",true,"alreadyConfirmed",false));
    }
    public record Review(BigDecimal rating,String content){}
    @PostMapping("/{id}/reviews") @Transactional(isolation=Isolation.READ_COMMITTED)
    public Map<String,Object> review(@RequestHeader(value="Authorization",required=false) String auth,@PathVariable long id,@RequestBody Review body){
        enabled();int rating=TradeCompletionPolicy.rating(body.rating());String content=TradeCompletionPolicy.content(body.content());
        long author=api.authenticatedMember(auth);var order=order(id,author,true);long target=TradeCompletionPolicy.counterparty(author,order);TradeCompletionPolicy.requireCompleted(order);
        var existing=db.queryForList("SELECT id,rating,content FROM sh_order_review WHERE order_id=? AND author_id=? FOR UPDATE",id,author);
        if(!existing.isEmpty()){
            var old=existing.get(0);
            if(((Number)old.get("rating")).intValue()!=rating||!content.equals(old.get("content")))throw new ResponseStatusException(HttpStatus.CONFLICT,"每方每单只能评价一次，已有评价不能覆盖");
            return ok(Map.of("reviewed",true,"alreadyReviewed",true));
        }
        db.update("INSERT INTO sh_order_review(order_id,author_id,target_id,rating,content) VALUES (?,?,?,?,?)",id,author,target,rating,content);
        api.recordOrderReview(id,author,target,rating);
        return ok(Map.of("reviewed",true,"alreadyReviewed",false));
    }
    @GetMapping("/{id}/reviews")
    public Map<String,Object> reviews(@RequestHeader(value="Authorization",required=false) String auth,@PathVariable long id){
        enabled();order(id,api.authenticatedMember(auth),false);
        return ok(db.queryForList("SELECT r.id,r.author_id,r.target_id,r.rating,r.content,r.create_time,CASE WHEN m.deleted=0 THEN m.nickname ELSE '用户已注销' END AS author_name FROM sh_order_review r LEFT JOIN sh_member m ON m.id=r.author_id WHERE r.order_id=? ORDER BY r.id",id));
    }
    private static ResponseStatusException bad(String message){return new ResponseStatusException(HttpStatus.BAD_REQUEST,message);}
    private static Map<String,Object> ok(Object data){return Map.of("code",0,"message","ok","data",data);}
}
