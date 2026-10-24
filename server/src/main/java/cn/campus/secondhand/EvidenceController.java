package cn.campus.secondhand;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import javax.imageio.ImageIO;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;

@RestController
@RequestMapping("/api")
@CrossOrigin
public class EvidenceController {
    private static final org.slf4j.Logger log=org.slf4j.LoggerFactory.getLogger(EvidenceController.class);
    private final JdbcTemplate db;
    private final ApiController api;
    private final Path root;
    public EvidenceController(JdbcTemplate db,ApiController api,@Value("${market.evidence-directory}") String directory) {
        this.db=db;this.api=api;this.root=Path.of(directory).toAbsolutePath().normalize();
    }
    private void check(String kind,long id,long member,boolean upload) {
        String sql=switch(kind) {
            case "REPORT" -> "SELECT id FROM sh_report WHERE id=? AND reporter_id=? AND deleted=0";
            case "REFUND" -> upload ? "SELECT id FROM sh_refund_request WHERE id=? AND applicant_id=? AND deleted=0" : "SELECT r.id FROM sh_refund_request r JOIN sh_trade_order o ON o.id=r.order_id WHERE r.id=? AND (o.buyer_id=? OR o.seller_id=?) AND r.deleted=0";
            default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"凭证类型无效");
        };
        Object[] args="REFUND".equals(kind)&&!upload?new Object[]{id,member,member}:new Object[]{id,member};
        if(db.queryForList(sql,args).isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND,"记录不存在或无权访问");
    }
    @PostMapping("/evidence/{kind}/{bizId}") @Transactional
    public Map<String,Object> upload(@RequestHeader(value="Authorization",required=false) String auth,@PathVariable String kind,@PathVariable long bizId,@RequestParam("file") MultipartFile file) throws IOException {
        long owner=api.authenticatedMember(auth);check(kind,bizId,owner,true);
        String table="REPORT".equals(kind)?"sh_report":"sh_refund_request";
        var business=db.queryForList("SELECT status FROM "+table+" WHERE id=? AND deleted=0 FOR UPDATE",bizId);
        if(business.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        Set<String> editable="REPORT".equals(kind)?Set.of("SUBMITTED","REVIEWING"):Set.of("PENDING_SELLER","UNDER_SERVICE_REVIEW","PENDING_ADMIN_DECISION");
        if(!editable.contains(String.valueOf(business.get(0).get("status"))))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"处理已结束，不能补传凭证");
        if(db.queryForList("SELECT id FROM sh_evidence WHERE kind=? AND biz_id=? FOR UPDATE",kind,bizId).size()>=4) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"最多 4 张凭证");
        var image=ProductImageController.decodeImage(file);
        Files.createDirectories(root);String id=UUID.randomUUID().toString();Path target=root.resolve(id+".png");
        try {
            if(!ImageIO.write(image,"png",target.toFile())) throw new IOException("PNG encoder unavailable");
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void afterCompletion(int status) {
                    if(status!=STATUS_COMMITTED) {
                        try { Files.deleteIfExists(target); }
                        catch(IOException exception) { log.warn("Failed to remove evidence file after transaction rollback: {}",target,exception); }
                    }
                }
            });
            db.update("INSERT INTO sh_evidence(id,kind,biz_id,owner_id) VALUES (?,?,?,?)",id,kind,bizId,owner);
            audit("MEMBER",owner,"EVIDENCE_UPLOAD",kind,bizId,id);
        } catch(Exception exception){Files.deleteIfExists(target);throw exception;}
        return ok(Map.of("id",id));
    }
    @GetMapping("/evidence/{kind}/{bizId}")
    public Map<String,Object> list(@RequestHeader(value="Authorization",required=false) String auth,@PathVariable String kind,@PathVariable long bizId) {
        check(kind,bizId,api.authenticatedMember(auth),false);
        return ok(db.queryForList("SELECT id,create_time FROM sh_evidence WHERE kind=? AND biz_id=? ORDER BY create_time,id",kind,bizId));
    }
    private Map<String,Object> record(String id) {
        if(!id.matches("[0-9a-f-]{36}")) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        var records=db.queryForList("SELECT * FROM sh_evidence WHERE id=?",id);
        if(records.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND);return records.get(0);
    }
    @GetMapping("/evidence-files/{id}")
    public ResponseEntity<FileSystemResource> file(@RequestHeader(value="Authorization",required=false) String auth,@PathVariable String id) {
        var evidence=record(id);check(String.valueOf(evidence.get("kind")),((Number)evidence.get("biz_id")).longValue(),api.authenticatedMember(auth),false);return response(id);
    }
    @GetMapping("/admin/evidence/{kind}/{bizId}")
    public Map<String,Object> staffList(@RequestHeader(value="Authorization",required=false) String auth,@PathVariable String kind,@PathVariable long bizId) {
        api.staffAccount(auth);
        if(!Set.of("REPORT","REFUND").contains(kind))throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        return ok(db.queryForList("SELECT id,create_time FROM sh_evidence WHERE kind=? AND biz_id=? ORDER BY create_time,id",kind,bizId));
    }
    @GetMapping("/admin/evidence-files/{id}")
    public ResponseEntity<FileSystemResource> staffFile(@RequestHeader(value="Authorization",required=false) String auth,@PathVariable String id) {
        var actor=api.staffAccount(auth);var evidence=record(id);var result=response(id);
        audit(String.valueOf(actor.get("role")),((Number)actor.get("id")).longValue(),"EVIDENCE_READ",String.valueOf(evidence.get("kind")),((Number)evidence.get("biz_id")).longValue(),id);
        return result;
    }
    private long ticketRefund(String auth,long ticketId) {
        var account=api.staffAccount(auth);
        var tickets=db.queryForList("SELECT handler_id,status FROM sh_support_ticket WHERE id=? AND deleted=0",ticketId);
        if(tickets.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        if("SERVICE".equals(account.get("role")) && (!Objects.equals(account.get("id"),tickets.get(0).get("handler_id")) || !"PROCESSING".equals(tickets.get(0).get("status")))) throw new ResponseStatusException(HttpStatus.FORBIDDEN,"仅可读取本人正在处理的工单凭证");
        var links=db.queryForList("SELECT refund_id FROM sh_refund_ticket WHERE ticket_id=?",ticketId);
        return links.isEmpty()?0:((Number)links.get(0).get("refund_id")).longValue();
    }
    @GetMapping("/admin/tickets/{ticketId}/evidence")
    public Map<String,Object> ticketEvidence(@RequestHeader(value="Authorization",required=false) String auth,@PathVariable long ticketId) {
        long refund=ticketRefund(auth,ticketId);
        return ok(db.queryForList("SELECT id,create_time FROM sh_evidence WHERE kind='REFUND' AND biz_id=? ORDER BY create_time,id",refund));
    }
    @GetMapping("/admin/tickets/{ticketId}/evidence/{id}")
    public ResponseEntity<FileSystemResource> ticketFile(@RequestHeader(value="Authorization",required=false) String auth,@PathVariable long ticketId,@PathVariable String id) {
        long refund=ticketRefund(auth,ticketId);var evidence=record(id);
        if(!"REFUND".equals(evidence.get("kind")) || ((Number)evidence.get("biz_id")).longValue()!=refund)throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        var result=response(id);var actor=api.staffAccount(auth);
        audit(String.valueOf(actor.get("role")),((Number)actor.get("id")).longValue(),"EVIDENCE_READ","REFUND",refund,id);
        return result;
    }
    private void audit(String type,long actor,String action,String kind,long business,String file) {
        var attributes=org.springframework.web.context.request.RequestContextHolder.getRequestAttributes();
        String address=attributes instanceof org.springframework.web.context.request.ServletRequestAttributes servlet?servlet.getRequest().getRemoteAddr():"unknown";
        db.update("INSERT INTO sh_audit_log(actor_type,actor_id,action,biz_type,biz_id,detail) VALUES (?,?,?,?,?,?)",type,actor,action,kind,business,"file="+file+";ip="+address);
    }
    private ResponseEntity<FileSystemResource> response(String id) {
        Path target=root.resolve(id+".png");if(!Files.isRegularFile(target))throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return ResponseEntity.ok().contentType(MediaType.IMAGE_PNG).cacheControl(CacheControl.noStore()).header("X-Content-Type-Options","nosniff").body(new FileSystemResource(target));
    }
    private Map<String,Object> ok(Object data){return Map.of("code",0,"message","ok","data",data);}
}
