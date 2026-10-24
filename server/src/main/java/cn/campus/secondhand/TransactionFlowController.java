package cn.campus.secondhand;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.util.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;

@RestController
@RequestMapping("/api/admin/transaction-flows")
@CrossOrigin
public class TransactionFlowController {
    private final JdbcTemplate db;
    private final ApiController api;
    private final StaffPermissionService permissions;
    public TransactionFlowController(JdbcTemplate db, ApiController api,StaffPermissionService permissions) { this.db = db; this.api = api;this.permissions=permissions; }

    @GetMapping @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Map<String, Object> list(@RequestHeader(value="Authorization", required=false) String auth,
            @RequestParam(defaultValue="1") int page, @RequestParam(defaultValue="50") int size,
            @RequestParam(required=false) Long orderId, @RequestParam(required=false) String flowNo,
            @RequestParam(required=false) String type,@RequestParam(required=false) String reviewStatus) {
        String role=String.valueOf(api.staffAccount(auth).get("role"));
        if (!Set.of("SUPER_ADMIN", "ADMIN").contains(role)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "仅管理员可查询全局交易流水");
        }
        if (page < 1 || page > 1000000 || size < 1 || size > 100 || orderId != null && orderId < 1) throw bad("分页或订单编号无效");
        StringBuilder where = new StringBuilder(" WHERE 1=1");
        List<Object> args = new ArrayList<>();
        if (orderId != null) { where.append(" AND order_id=?"); args.add(orderId); }
        if (flowNo != null && !flowNo.isBlank()) {
            flowNo = flowNo.trim(); if (flowNo.length() > 64) throw bad("流水编号过长");
            where.append(" AND flow_no=?"); args.add(flowNo);
        }
        if (type != null && !type.isBlank()) {
            type = type.trim(); if (!Set.of("PAY", "REFUND").contains(type)) throw bad("流水类型无效");
            where.append(" AND type=?"); args.add(type);
        }
        boolean enabled=permissions.personalEnabled();
        if(reviewStatus!=null&&!reviewStatus.isBlank()){
            if(!enabled||!Set.of("PENDING","APPROVED","EXCEPTION").contains(reviewStatus))throw bad("审核状态无效或当前版本未启用审核");
            where.append(" AND COALESCE(r.status,'PENDING')=?");args.add(reviewStatus);
        }
        String from=" FROM sh_transaction_flow f"+(enabled?" LEFT JOIN sh_transaction_flow_review r ON r.flow_id=f.id":"");
        Long total = db.queryForObject("SELECT COUNT(*)"+from + where, Long.class, args.toArray());
        args.add(size); args.add((long)(page - 1) * size);
        String fields="f.id,f.flow_no,f.order_id,f.type,f.amount,f.status,f.create_time"+(enabled?",COALESCE(r.status,'PENDING') AS review_status,r.reason AS review_reason,r.reviewer_id,r.review_time,COALESCE(r.version,0) AS review_version":"");
        var records = db.queryForList("SELECT "+fields+from+ where + " ORDER BY f.id DESC LIMIT ? OFFSET ?", args.toArray());
        return Map.of("code", 0, "message", "ok", "data", Map.of("records", records, "total", total, "page", page, "size", size,"reviewEnabled",enabled,"canReview",enabled&&"SUPER_ADMIN".equals(role)));
    }
    public record Review(String status,String reason,long version){}
    static String reviewStatus(String status){if(!Set.of("APPROVED","EXCEPTION").contains(Objects.toString(status,"")))throw bad("审核结果须为通过或异常");return status;}
    @PostMapping("/{id}/review") @Transactional(isolation=Isolation.READ_COMMITTED)
    public Map<String,Object> review(@RequestHeader(value="Authorization",required=false) String auth,@PathVariable long id,@RequestBody Review body){
        var actor=api.lockedStaffAccount(auth);String role=String.valueOf(actor.get("role"));long actorId=((Number)actor.get("id")).longValue();
        if(!"SUPER_ADMIN".equals(role))throw new ResponseStatusException(HttpStatus.FORBIDDEN,"仅系统总管可审核交易流水");
        permissions.require(role,actorId,"flow:review");
        if(!permissions.personalEnabled())throw new ResponseStatusException(HttpStatus.CONFLICT,"当前版本尚未启用流水审核");
        String status=reviewStatus(body.status()),reason=StaffLifecycleController.reason(body.reason());
        if(body.version()<0)throw bad("审核版本无效");
        if(db.queryForList("SELECT id FROM sh_transaction_flow WHERE id=? FOR UPDATE",id).isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND,"流水不存在");
        var rows=db.queryForList("SELECT status,reason,version FROM sh_transaction_flow_review WHERE flow_id=? FOR UPDATE",id);
        long version=rows.isEmpty()?0:((Number)rows.get(0).get("version")).longValue();
        if(!rows.isEmpty()&&!"PENDING".equals(rows.get(0).get("status"))){
            if(status.equals(rows.get(0).get("status"))&&reason.equals(rows.get(0).get("reason")))return ok(Map.of("alreadyReviewed",true,"version",version));
            throw new ResponseStatusException(HttpStatus.CONFLICT,"流水已审核，不能直接覆盖决定");
        }
        if(version!=body.version())throw new ResponseStatusException(HttpStatus.CONFLICT,"审核版本已变化，请刷新");
        if(rows.isEmpty())db.update("INSERT INTO sh_transaction_flow_review(flow_id,status,reason,reviewer_id,review_time,version) VALUES (?,?,?,?,CURRENT_TIMESTAMP,1)",id,status,reason,actorId);
        else db.update("UPDATE sh_transaction_flow_review SET status=?,reason=?,reviewer_id=?,review_time=CURRENT_TIMESTAMP,version=version+1 WHERE flow_id=?",status,reason,actorId,id);
        api.auditFlowReview(actorId,id,status,reason);
        return ok(Map.of("alreadyReviewed",false,"version",version+1));
    }
    private static Map<String,Object> ok(Object data){return Map.of("code",0,"message","ok","data",data);}
    private static ResponseStatusException bad(String message) { return new ResponseStatusException(HttpStatus.BAD_REQUEST, message); }
}
