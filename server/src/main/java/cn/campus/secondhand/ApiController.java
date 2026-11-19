package cn.campus.secondhand;

import org.springframework.security.crypto.bcrypt.BCrypt;
import org.springframework.http.HttpStatus;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.security.SecureRandom;

@RestController
@RequestMapping("/api")
@CrossOrigin
public class ApiController {
    private final JdbcTemplate db;
    private final ObjectMapper json;
    private final StaffPermissionService permissions;
    private final ProductReviewRules reviewRules;
    private final TicketPriorityService priorities;
    @Value("${market.order-payment-timeout-minutes:30}") private int orderPaymentTimeoutMinutes;
    @Value("${spring.flyway.target:3}") private String schemaTarget="3";
    private final Map<String, Long> memberSessions = new ConcurrentHashMap<>();
    private final Map<String, Long> adminSessions = new ConcurrentHashMap<>();
    private static final DateTimeFormatter NO_FORMAT = DateTimeFormatter.ofPattern("yyyyMMddHHmmssSSS");

    public ApiController(JdbcTemplate db,ObjectMapper json,StaffPermissionService permissions,ProductReviewRules reviewRules,TicketPriorityService priorities) { this.db = db; this.json=json; this.permissions=permissions;this.reviewRules=reviewRules;this.priorities=priorities; initialiseAdmin(); }
    long authenticatedMember(String auth) { return member(auth); }
    void revokeMemberSessionsAfterCommit(long id) {
        afterCommit(() -> memberSessions.entrySet().removeIf(entry -> entry.getValue()==id));
    }
    void revokeStaffSessionsAfterCommit(long id) {
        afterCommit(() -> adminSessions.entrySet().removeIf(entry -> entry.getValue()==id));
    }
    void auditStaffLifecycle(long actor,String action,long target,String detail) {
        audit(actor,action,"ADMIN",target,detail);
    }
    void auditProductImage(long owner,String action,long productId,String imageId) {
        audit("MEMBER",owner,action,"PRODUCT",productId,"result=SUCCESS;imageId="+imageId);
    }

    private void initialiseAdmin() {
        Integer count = db.queryForObject("SELECT COUNT(*) FROM sh_admin WHERE username='admin'", Integer.class);
        if (count != null && count == 0) {
            String alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789";
            SecureRandom random = new SecureRandom();
            StringBuilder password = new StringBuilder();
            for (int i = 0; i < 18; i++) password.append(alphabet.charAt(random.nextInt(alphabet.length())));
            db.update("INSERT INTO sh_admin(username,password,display_name,role) VALUES (?,?,?,'SUPER_ADMIN')", "admin", BCrypt.hashpw(password.toString(), BCrypt.gensalt()), "系统总管");
            System.out.println("已创建本地管理员账号 admin；初始密码：" + password + "（请首次登录后立即通过数据库或配置重置）");
        }
        Integer faqCount = db.queryForObject("SELECT COUNT(*) FROM sh_faq", Integer.class);
        db.update("UPDATE sh_faq SET answer=? WHERE question=? AND answer=?", "已支付或已发货的订单可申请退款。卖家同意后完成模拟退款；卖家拒绝则自动转为售后争议工单，经客服上报后由管理员终审。处理进度可在退款与售后及站内消息中查看。", "如何申请退款？", "已支付或已发货的订单可在我的订单中提交退款申请，管理员终审后会通过站内消息通知结果。");
        if (faqCount != null && faqCount == 0) {
            db.update("INSERT INTO sh_faq(question,answer,keywords,sort_order) VALUES (?,?,?,?)", "如何完成交易？", "买家下单并模拟支付后，卖家发货，买家确认收货即可完成交易。校内交易建议当面验货后再确认收货。", "交易 下单 支付 发货 收货", 1);
            db.update("INSERT INTO sh_faq(question,answer,keywords,sort_order) VALUES (?,?,?,?)", "如何申请退款？", "已支付或已发货的订单可申请退款。卖家同意后完成模拟退款；卖家拒绝则自动转为售后争议工单，经客服上报后由管理员终审。处理进度可在退款与售后及站内消息中查看。", "退款 售后 退货", 2);
            db.update("INSERT INTO sh_faq(question,answer,keywords,sort_order) VALUES (?,?,?,?)", "遇到纠纷怎么办？", "可先联系交易对方；仍无法解决时，请提交客服工单并说明订单和问题详情，管理员会介入处理。", "纠纷 投诉 举报 客服 工单", 3);
        }
    }

    @PostMapping("/auth/register") @Transactional
    public Map<String,Object> register(@RequestBody Map<String,Object> body) {
        String username = required(body,"username",32), password = required(body,"password",64), nickname = required(body,"nickname",64);
        if (username.length() < 3 || password.length() < 6) throw bad("用户名至少 3 位，密码至少 6 位");
        try { db.update("INSERT INTO sh_member(username,password,nickname,status) VALUES (?,?,?,0)", username, BCrypt.hashpw(password, BCrypt.gensalt()), nickname); }
        catch (Exception e) { throw bad("用户名已存在"); }
        return loginMember(username,password);
    }

    @PostMapping("/auth/login") @Transactional
    public Map<String,Object> login(@RequestBody Map<String,Object> body) { return loginMember(required(body,"username",32), required(body,"password",64)); }
    private Map<String,Object> loginMember(String username, String password) {
        List<Map<String,Object>> members = db.queryForList("SELECT id,password,nickname,status FROM sh_member WHERE username=? AND deleted=0 FOR UPDATE", username);
        if (members.isEmpty() || !BCrypt.checkpw(password, String.valueOf(members.get(0).get("password")))) throw bad("用户名或密码错误");
        Map<String,Object> member = members.get(0); if (number(member,"status") != 0) throw bad("账户已停用");
        String token = UUID.randomUUID().toString(); memberSessions.put(token, number(member,"id"));
        return ok(Map.of("token",token,"nickname",member.get("nickname"),"memberId",member.get("id")));
    }
    @PostMapping("/auth/logout") public Map<String,Object> logout(@RequestHeader(value="Authorization",required=false) String auth) { memberSessions.remove(token(auth)); return ok(true); }
    @PostMapping("/auth/change-password") @Transactional
    public Map<String,Object> changeMemberPassword(@RequestHeader(value="Authorization",required=false) String auth,@RequestBody Map<String,Object> body) {
        long id = member(auth); String current = required(body,"currentPassword",64), next = required(body,"newPassword",64);
        if (next.length() < 6) throw bad("新密码至少需要 6 位");
        Map<String,Object> account = one("SELECT password,status FROM sh_member WHERE id=? AND deleted=0 FOR UPDATE",id);
        if(number(account,"status")!=0)throw bad("账户已停用");
        if (!BCrypt.checkpw(current,String.valueOf(account.get("password")))) throw bad("当前密码不正确");
        db.update("UPDATE sh_member SET password=? WHERE id=?",BCrypt.hashpw(next,BCrypt.gensalt()),id);
        if(Set.of("4","5").contains(schemaTarget))db.update("UPDATE sh_member_recovery SET used_at=CURRENT_TIMESTAMP WHERE member_id=? AND used_at IS NULL",id);
        audit("MEMBER",id,"MEMBER_PASSWORD_CHANGE","MEMBER",id,"result=SUCCESS;recoveryCredential="+(Set.of("4","5").contains(schemaTarget)?"REVOKED":"UNAVAILABLE"));
        revokeMemberSessionsAfterCommit(id);
        return ok(true);
    }
    @PutMapping("/profile")
    public Map<String,Object> updateProfile(@RequestHeader(value="Authorization",required=false) String auth,@RequestBody Map<String,Object> body) {
        long id = member(auth); String nickname = required(body,"nickname",64);
        db.update("UPDATE sh_member SET nickname=? WHERE id=?",nickname,id);
        return ok(Map.of("memberId",id,"nickname",nickname));
    }
    @PostMapping("/admin/auth/login") @Transactional
    public Map<String,Object> adminLogin(@RequestBody Map<String,Object> body) {
        List<Map<String,Object>> admins = db.queryForList("SELECT id,password,display_name,role FROM sh_admin WHERE username=? AND status=0 FOR UPDATE", required(body,"username",32));
        if (admins.isEmpty() || !BCrypt.checkpw(required(body,"password",64), String.valueOf(admins.get(0).get("password")))) throw bad("管理员账号或密码错误");
        String token = UUID.randomUUID().toString(); adminSessions.put(token,number(admins.get(0),"id"));
        return ok(Map.of("token",token,"displayName",admins.get(0).get("display_name"),"role",admins.get(0).get("role")));
    }
    @PostMapping("/admin/auth/logout")
    public Map<String,Object> adminLogout(@RequestHeader(value="Authorization",required=false) String auth) { adminSessions.remove(token(auth)); return ok(true); }

    @GetMapping("/admin/auth/me")
    public Map<String,Object> adminMe(@RequestHeader(value="Authorization",required=false) String auth) { return ok(staffAccount(auth)); }

    Map<String,Object> staffAccount(String auth) {
        Long id = adminSessions.get(token(auth));
        if (id == null) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"请先登录工作台");
        List<Map<String,Object>> accounts = db.queryForList("SELECT id,username,display_name,role,status FROM sh_admin WHERE id=? AND status=0",id);
        if (accounts.isEmpty()) { adminSessions.remove(token(auth)); throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"工作台账户已停用"); }
        return accounts.get(0);
    }
    Map<String,Object> lockedStaffAccount(String auth) {
        long id=number(staffAccount(auth),"id");
        var accounts=db.queryForList("SELECT id,username,display_name,role,status FROM sh_admin WHERE id=? AND status=0 FOR UPDATE",id);
        if(accounts.isEmpty())throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"工作台账户已停用或退休");
        return accounts.get(0);
    }

    @GetMapping("/admin/staff")
    public Map<String,Object> staff(@RequestHeader(value="Authorization",required=false) String auth) {
        var actor=staffManagementActor(auth,"staff:read");
        boolean serviceOnly=StaffManagementScope.serviceOnly(String.valueOf(actor.get("role")));
        return ok(db.queryForList("""
            SELECT a.id,a.username,a.display_name,a.role,a.status,a.create_time,
                   COALESCE(h.accepted_count,0) AS accepted_count,
                   COALESCE(h.resolved_count,0) AS resolved_count,
                   COALESCE(h.escalated_count,0) AS escalated_count,
                   COALESCE(t.active_count,0) AS active_count
            FROM sh_admin a
            LEFT JOIN (
                SELECT actor_id,
                       SUM(CASE WHEN action='START_PROCESSING' THEN 1 ELSE 0 END) AS accepted_count,
                       SUM(CASE WHEN action='RESOLVE' THEN 1 ELSE 0 END) AS resolved_count,
                       SUM(CASE WHEN action='ESCALATE' THEN 1 ELSE 0 END) AS escalated_count
                FROM sh_ticket_history WHERE actor_type='SERVICE' GROUP BY actor_id
            ) h ON h.actor_id=a.id AND a.role='SERVICE'
            LEFT JOIN (
                SELECT handler_id,COUNT(*) AS active_count FROM sh_support_ticket
                WHERE deleted=0 AND status='PROCESSING' GROUP BY handler_id
            ) t ON t.handler_id=a.id AND a.role='SERVICE'
            WHERE (?=0 OR a.role='SERVICE')
            ORDER BY a.id
            """,serviceOnly?1:0));
    }

    @PostMapping("/admin/staff") @Transactional
    public Map<String,Object> createStaff(@RequestHeader(value="Authorization",required=false) String auth,@RequestBody Map<String,Object> body) {
        var account=staffManagementActor(auth,"staff:manage");long actor=number(account,"id"); String role=required(body,"role",24), username=required(body,"username",32), password=required(body,"password",64);
        if (!Set.of("ADMIN","SERVICE").contains(role)) throw bad("仅支持创建管理员或客服账户");
        StaffManagementScope.requireTarget(String.valueOf(account.get("role")),role);
        if (username.length()<3 || password.length()<10) throw bad("用户名至少 3 位，密码至少 10 位");
        if (db.queryForObject("SELECT COUNT(*) FROM sh_admin WHERE username=?",Integer.class,username)>0) throw bad("账号已存在");
        db.update("INSERT INTO sh_admin(username,password,display_name,role,status) VALUES (?,?,?,?,0)",username,BCrypt.hashpw(password,BCrypt.gensalt()),required(body,"displayName",64),role);
        long created=number(one("SELECT id FROM sh_admin WHERE username=?",username),"id");
        permissions.initializePersonal(created,role);
        audit(actor,"STAFF_CREATE","ADMIN",created,"创建工作台账户："+role);
        return ok(true);
    }

    @PostMapping("/admin/staff/{id}/status") @Transactional
    public Map<String,Object> staffStatus(@RequestHeader(value="Authorization",required=false) String auth,@PathVariable long id,@RequestBody Map<String,Object> body) {
        var actorAccount=staffManagementActor(auth,"staff:manage");long actor=number(actorAccount,"id"); int status=integer(body,"status",-1);
        if (status!=0 && status!=1) throw bad("账户状态无效");
        Map<String,Object> account=one("SELECT role,status FROM sh_admin WHERE id=? FOR UPDATE",id);
        StaffManagementScope.requireTarget(String.valueOf(actorAccount.get("role")),String.valueOf(account.get("role")));
        if(number(account,"status")==2)throw bad("已退休账户不能停用或恢复，请创建新账户");
        if (actor==id || "SUPER_ADMIN".equals(account.get("role"))) throw bad("不能停用系统总管或当前账户");
        db.update("UPDATE sh_admin SET status=? WHERE id=?",status,id);
        if(status==1) afterCommit(() -> adminSessions.entrySet().removeIf(entry -> entry.getValue()==id));
        audit(actor,status==0?"STAFF_ENABLE":"STAFF_DISABLE","ADMIN",id,"工作台账户状态变更"); return ok(true);
    }
    private Map<String,Object> staffManagementActor(String auth,String permission){
        var actor=org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive()?lockedStaffAccount(auth):staffAccount(auth);
        StaffManagementScope.serviceOnly(String.valueOf(actor.get("role")));
        permissions.require(String.valueOf(actor.get("role")),permission);
        return actor;
    }
    @PostMapping("/admin/auth/change-password") @Transactional
    public Map<String,Object> changeAdminPassword(@RequestHeader(value="Authorization",required=false) String auth,@RequestBody Map<String,Object> body) {
        long id = admin(auth); String current = required(body,"currentPassword",64), next = required(body,"newPassword",64);
        if (next.length() < 10) throw bad("新密码至少需要 10 位");
        Map<String,Object> account = one("SELECT password FROM sh_admin WHERE id=? FOR UPDATE",id);
        if (!BCrypt.checkpw(current,String.valueOf(account.get("password")))) throw bad("当前密码不正确");
        db.update("UPDATE sh_admin SET password=? WHERE id=?",BCrypt.hashpw(next,BCrypt.gensalt()),id);
        audit(id,"ADMIN_PASSWORD_CHANGE","ADMIN",id,"管理员已修改登录密码");
        return ok(true);
    }

    public record MarketProduct(long id,long seller_id,String title,String category,BigDecimal price,Integer condition_level,String description,String status,LocalDateTime create_time,String seller_nickname,int want_count) {}
    public record MarketPage(List<MarketProduct> records,long total,int page,int size) {}
    public record MarketResponse(int code,String message,MarketPage data) {}
    @GetMapping("/products") @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public MarketResponse products(@RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="12") int size,
            @RequestParam(required=false) String keyword,@RequestParam(required=false) String category,
            @RequestParam(required=false) BigDecimal minPrice,@RequestParam(required=false) BigDecimal maxPrice,
            @RequestParam(defaultValue="0") int minCondition,@RequestParam(defaultValue="default") String sort) {
        MarketQuery query=MarketQuery.build(page,size,keyword,category,minPrice,maxPrice,minCondition,sort);
        long total=Objects.requireNonNull(db.queryForObject("SELECT COUNT(*) FROM sh_product p"+query.where(),Long.class,query.arguments().toArray()));
        List<Object> arguments=new ArrayList<>(query.arguments());arguments.add(size);arguments.add((long)(page-1)*size);
        List<MarketProduct> records=db.query("SELECT p.id,p.seller_id,p.title,p.category,p.price,p.condition_level,p.description,p.status,p.create_time,(SELECT COUNT(*) FROM sh_member_favorite f WHERE f.product_id=p.id) AS want_count,CASE WHEN m.deleted=0 THEN m.nickname ELSE '用户已注销' END AS seller_nickname FROM sh_product p LEFT JOIN sh_member m ON m.id=p.seller_id"+query.where()+" ORDER BY "+query.order()+" LIMIT ? OFFSET ?",
            (row,index)->new MarketProduct(row.getLong("id"),row.getLong("seller_id"),row.getString("title"),row.getString("category"),row.getBigDecimal("price"),row.getObject("condition_level",Integer.class),row.getString("description"),row.getString("status"),row.getTimestamp("create_time").toLocalDateTime(),row.getString("seller_nickname"),row.getInt("want_count")),arguments.toArray());
        return new MarketResponse(0,"ok",new MarketPage(records,total,page,size));
    }
    @GetMapping("/products/{id}")
    public Map<String,Object> publicProduct(@PathVariable long id) {
        return ok(one("SELECT p.id,p.seller_id,p.title,p.category,p.price,p.condition_level,p.description,p.status,p.create_time,(SELECT COUNT(*) FROM sh_member_favorite f WHERE f.product_id=p.id) AS want_count,CASE WHEN m.deleted=0 THEN m.nickname ELSE '用户已注销' END AS seller_nickname FROM sh_product p LEFT JOIN sh_member m ON m.id=p.seller_id WHERE p.id=? AND p.deleted=0 AND p.status='ON_SALE'",id));
    }
    public record Publication(long id,long seller_id,String title,String category,BigDecimal price,Integer condition_level,String description,String status,LocalDateTime create_time) {}
    public record PublicationPage(List<Publication> records,long total,int page,int size) {}
    public record PublicationResponse(int code,String message,PublicationPage data) {}
    @GetMapping("/products/mine") @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public PublicationResponse myProducts(@RequestHeader(value="Authorization",required=false) String auth,
            @RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="12") int size,
            @RequestParam(required=false) String status) {
        long owner=member(auth);validatePublicationPage(page,size,status);
        String where=" WHERE seller_id=? AND deleted=0";List<Object> args=new ArrayList<>();args.add(owner);
        if(status!=null&&!status.isBlank()){where+=" AND status=?";args.add(status);}
        long total=Objects.requireNonNull(db.queryForObject("SELECT COUNT(*) FROM sh_product"+where,Long.class,args.toArray()));
        args.add(size);args.add((long)(page-1)*size);
        List<Publication> records=db.query("SELECT id,seller_id,title,category,price,condition_level,description,status,create_time FROM sh_product"+where+" ORDER BY id DESC LIMIT ? OFFSET ?",
            (row,index)->new Publication(row.getLong("id"),row.getLong("seller_id"),row.getString("title"),row.getString("category"),row.getBigDecimal("price"),row.getObject("condition_level",Integer.class),row.getString("description"),row.getString("status"),row.getTimestamp("create_time").toLocalDateTime()),args.toArray());
        return new PublicationResponse(0,"ok",new PublicationPage(records,total,page,size));
    }
    static void validatePublicationPage(int page,int size,String status){
        if(page<1||page>1_000_000||size<1||size>100||status!=null&&!status.isBlank()&&!Set.of("ON_SALE","LOCKED","OFF_SHELF","SOLD").contains(status))throw bad("商品分页或状态筛选无效");
    }
    @PostMapping("/products") @Transactional
    public Map<String,Object> createProduct(@RequestHeader(value="Authorization",required=false) String auth,@RequestBody Map<String,Object> body) {
        long member = member(auth); String title=required(body,"title",120); BigDecimal price=productPrice(body);
        String category=text(body,"category",32,"生活用品"), description=text(body,"description",2000,""); int condition=productCondition(body);
        var key=new org.springframework.jdbc.support.GeneratedKeyHolder();
        db.update(connection -> {var statement=connection.prepareStatement("INSERT INTO sh_product(seller_id,title,category,price,condition_level,description,status,version) VALUES (?,?,?,?,?,?,'ON_SALE',0)",java.sql.Statement.RETURN_GENERATED_KEYS);statement.setLong(1,member);statement.setString(2,title);statement.setString(3,category);statement.setBigDecimal(4,price);statement.setInt(5,condition);statement.setString(6,description);return statement;},key);
        long id=Objects.requireNonNull(key.getKey()).longValue();
        audit("MEMBER",member,"PRODUCT_CREATE","PRODUCT",id,"result=SUCCESS;status=ON_SALE");
        scanProductRules(id);
        return ok(one("SELECT id,seller_id,title,category,price,condition_level,description,status FROM sh_product WHERE id=?",id));
    }
    @PutMapping("/products/{id}") @Transactional
    public Map<String,Object> updateProduct(@RequestHeader(value="Authorization",required=false) String auth,@PathVariable long id,@RequestBody Map<String,Object> body) {
        long m=member(auth);String title=required(body,"title",120);BigDecimal price=productPrice(body);
        int n=db.update("UPDATE sh_product SET title=?,category=?,price=?,condition_level=?,description=?,version=version+1 WHERE id=? AND seller_id=? AND status='ON_SALE'",title,text(body,"category",32,"生活用品"),price,productCondition(body),text(body,"description",2000,""),id,m);
        if(n==0)throw bad("商品不存在、已锁定或无权编辑");
        audit("MEMBER",m,"PRODUCT_UPDATE","PRODUCT",id,"result=SUCCESS;status=ON_SALE;fields=title,category,price,conditionLevel,description");
        scanProductRules(id);
        return ok(one("SELECT id,seller_id,title,category,price,condition_level,description,status FROM sh_product WHERE id=?",id));
    }
    static BigDecimal productPrice(Map<String,Object> body) {
        BigDecimal price=decimal(body,"price");
        if(price.compareTo(new BigDecimal("0.01"))<0||price.compareTo(new BigDecimal("99999999.99"))>0)
            throw bad("价格须为 0.01 至 99999999.99 元");
        try{return price.setScale(2,java.math.RoundingMode.UNNECESSARY);}
        catch(ArithmeticException exception){throw bad("价格最多支持两位有效小数，不能自动舍入");}
    }
    static int productCondition(Map<String,Object> body) {
        int value=integer(body,"conditionLevel",8);
        if(value<7||value>9)throw bad("成色仅支持七成新、八成新或九成新");
        return value;
    }
    @PostMapping("/products/{id}/off-shelf") @Transactional
    public Map<String,Object> offShelf(@RequestHeader(value="Authorization",required=false) String auth,@PathVariable long id) {
        long m=member(auth);int n=db.update("UPDATE sh_product SET status='OFF_SHELF',version=version+1 WHERE id=? AND seller_id=? AND status='ON_SALE'",id,m);
        if(n==0)throw bad("商品不能下架");
        audit("MEMBER",m,"PRODUCT_OFF_SHELF","PRODUCT",id,"result=SUCCESS;from=ON_SALE;to=OFF_SHELF");
        return ok(true);
    }

    @PostMapping("/orders") @Transactional(isolation=Isolation.READ_COMMITTED)
    public Map<String,Object> createOrder(@RequestHeader(value="Authorization",required=false) String auth,@RequestHeader(value="Idempotency-Key",required=false) String key,@RequestBody Map<String,Object> body) {
        long buyer=member(auth), productId=longValue(body,"productId"), addressId=longValue(body,"addressId"); if(key==null||key.isBlank())key=UUID.randomUUID().toString();
        one("SELECT id FROM sh_member WHERE id=? AND deleted=0 AND status=0 FOR UPDATE",buyer);
        if(key.length()>80)throw bad("幂等键长度不能超过 80 字符");
        List<Map<String,Object>> old=db.queryForList("SELECT * FROM sh_trade_order WHERE idempotency_key=? FOR UPDATE",key);
        if(!old.isEmpty()) {
            Map<String,Object> existing=old.get(0);
            if(number(existing,"buyer_id")!=buyer)throw bad("幂等键已被使用，请重新提交");
            if(number(existing,"product_id")!=productId)throw bad("相同幂等键不能用于不同商品");
            try {if(existing.get("address_snapshot")==null||json.readTree(String.valueOf(existing.get("address_snapshot"))).path("addressId").asLong(-1)!=addressId) throw bad("相同幂等键不能用于不同收货地址");} catch(JsonProcessingException error) {throw new IllegalStateException("订单地址快照无效",error);}
            return ok(existing);
        }
        Map<String,Object> address=one("SELECT id,recipient_name,phone,detail FROM sh_member_address WHERE id=? AND member_id=? AND deleted=0 FOR UPDATE",addressId,buyer);
        String snapshot;
        try {snapshot=json.writeValueAsString(Map.of("addressId",addressId,"recipientName",address.get("recipient_name"),"phone",address.get("phone"),"detail",address.get("detail")));} catch(JsonProcessingException error) {throw new IllegalStateException(error);}
        Map<String,Object> product=one("SELECT * FROM sh_product WHERE id=? AND deleted=0",productId); long seller=number(product,"seller_id"); if(seller==buyer)throw bad("不能购买自己的商品");
        int changed=db.update("UPDATE sh_product SET status='LOCKED',version=version+1 WHERE id=? AND status='ON_SALE' AND version=?",productId,number(product,"version")); if(changed==0)throw bad("商品已被他人锁定或下架");
        String orderNo="SH"+NO_FORMAT.format(LocalDateTime.now())+UUID.randomUUID().toString().replace("-","").substring(0,12);
        db.update("INSERT INTO sh_trade_order(order_no,buyer_id,seller_id,product_id,amount,status,idempotency_key,address_snapshot) VALUES (?,?,?,?,?,'PENDING_PAYMENT',?,?)",orderNo,buyer,seller,productId,product.get("price"),key,snapshot);
        Map<String,Object> created=one("SELECT * FROM sh_trade_order WHERE order_no=?",orderNo);
        if(permissions.personalEnabled())db.update("INSERT INTO sh_order_confirmation(order_id,required,seller_id) VALUES (?,1,?)",number(created,"id"),seller);
        orderHistory(number(created,"id"),"MEMBER",buyer,"CREATE",null,"PENDING_PAYMENT",null);
        return ok(created);
    }
    public record MemberOrder(long id,String order_no,long buyer_id,long seller_id,long product_id,BigDecimal amount,String status,String logistics_no,String address_snapshot,LocalDateTime create_time) {}
    public record MemberOrderPage(List<MemberOrder> records,long total,int page,int size) {}
    public record MemberOrderResponse(int code,String message,MemberOrderPage data) {}
    @GetMapping("/orders/mine") @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public MemberOrderResponse mine(@RequestHeader(value="Authorization",required=false) String auth,
            @RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="12") int size,
            @RequestParam(required=false) String status,@RequestParam(defaultValue="ALL") String direction) {
        long member=member(auth);OrderListQuery query=OrderListQuery.build(member,page,size,status,direction);
        long total=Objects.requireNonNull(db.queryForObject("SELECT COUNT(*) FROM sh_trade_order"+query.where(),Long.class,query.arguments().toArray()));
        List<Object> arguments=new ArrayList<>(query.arguments());arguments.add(size);arguments.add((long)(page-1)*size);
        List<MemberOrder> records=db.query("SELECT id,order_no,buyer_id,seller_id,product_id,amount,status,logistics_no,address_snapshot,create_time FROM sh_trade_order"+query.where()+" ORDER BY id DESC LIMIT ? OFFSET ?",
            (row,index)->new MemberOrder(row.getLong("id"),row.getString("order_no"),row.getLong("buyer_id"),row.getLong("seller_id"),row.getLong("product_id"),row.getBigDecimal("amount"),row.getString("status"),row.getString("logistics_no"),row.getLong("buyer_id")!=member&&Set.of("PENDING_PAYMENT","CANCELED").contains(row.getString("status"))?null:row.getString("address_snapshot"),row.getTimestamp("create_time").toLocalDateTime()),arguments.toArray());
        return new MemberOrderResponse(0,"ok",new MemberOrderPage(records,total,page,size));
    }
    @PostMapping("/orders/{id}/pay") @Transactional(isolation=Isolation.READ_COMMITTED)
    public Map<String,Object> pay(@RequestHeader(value="Authorization",required=false) String auth,@PathVariable long id) {
        long buyer=member(auth);
        Map<String,Object> order=one("SELECT * FROM sh_trade_order WHERE id=? AND buyer_id=? AND deleted=0 FOR UPDATE",id,buyer);
        if(!db.queryForList("SELECT id FROM sh_transaction_flow WHERE order_id=? AND type='PAY' AND status='SUCCESS' FOR UPDATE",id).isEmpty()) return ok(true);
        mustStatus(order,"PENDING_PAYMENT");
        if(db.update("UPDATE sh_trade_order SET status='PAID' WHERE id=? AND status='PENDING_PAYMENT'",id)!=1) throw bad("订单状态已变化，请刷新后重试");
        flow(id,"PAY",order.get("amount"));
        orderHistory(id,"MEMBER",buyer,"PAY","PENDING_PAYMENT","PAID",null);
        notice(number(order,"seller_id"),"ORDER","商品已付款",permissions.personalEnabled()?"买家已完成模拟支付，请先确认接单再发货。":"买家已完成模拟支付，请尽快发货。","ORDER",id);
        return ok(true);
    }
    @PostMapping("/orders/{id}/cancel") @Transactional
    public Map<String,Object> cancel(@RequestHeader(value="Authorization",required=false) String auth,@PathVariable long id) {
        Map<String,Object> order=ownedBuyer(auth,id); mustStatus(order,"PENDING_PAYMENT");
        if(db.update("UPDATE sh_trade_order SET status='CANCELED' WHERE id=? AND status='PENDING_PAYMENT'",id)!=1) throw bad("订单状态已变化，请刷新后重试");
        db.update("UPDATE sh_product SET status='ON_SALE',version=version+1 WHERE id=? AND status='LOCKED'",number(order,"product_id"));
        orderHistory(id,"MEMBER",number(order,"buyer_id"),"CANCEL","PENDING_PAYMENT","CANCELED",null);
        notice(number(order,"seller_id"),"ORDER","订单已取消","买家已取消待支付订单，商品已恢复在售。","ORDER",id);
        return ok(true);
    }
    @Scheduled(fixedDelayString = "${market.order-expiry-check-delay-ms:60000}")
    @Transactional
    public void cancelExpiredPendingOrders() {
        List<Map<String,Object>> expired = db.queryForList("SELECT id,product_id,seller_id FROM sh_trade_order WHERE deleted=0 AND status='PENDING_PAYMENT' AND create_time < DATE_SUB(NOW(), INTERVAL " + orderPaymentTimeoutMinutes + " MINUTE)");
        for (Map<String,Object> order : expired) {
            long orderId = number(order,"id");
            if (db.update("UPDATE sh_trade_order SET status='CANCELED' WHERE id=? AND status='PENDING_PAYMENT'",orderId) == 1) {
                db.update("UPDATE sh_product SET status='ON_SALE',version=version+1 WHERE id=? AND status='LOCKED'",number(order,"product_id"));
                orderHistory(orderId,"SYSTEM",0,"EXPIRE","PENDING_PAYMENT","CANCELED",null);
                notice(number(order,"seller_id"),"ORDER","订单已超时取消","买家未在规定时间内支付，商品已恢复在售。","ORDER",orderId);
            }
        }
    }
    @PostMapping("/orders/{id}/ship") @Transactional
    public Map<String,Object> ship(@RequestHeader(value="Authorization",required=false) String auth,@PathVariable long id,@RequestBody(required=false) Map<String,Object> body) {
        long seller=member(auth); Map<String,Object> order=one("SELECT * FROM sh_trade_order WHERE id=? AND seller_id=? AND deleted=0 FOR UPDATE",id,seller); mustStatus(order,"PAID");
        if(permissions.personalEnabled()){
            var confirmation=one("SELECT required,confirmed_at FROM sh_order_confirmation WHERE order_id=? FOR UPDATE",id);
            TradeCompletionPolicy.requireConfirmed(confirmation);
            if(!db.queryForList("SELECT id FROM sh_refund_request WHERE order_id=? AND deleted=0 AND status NOT IN ('APPROVED','REJECTED') ORDER BY id FOR UPDATE",id).isEmpty())throw bad("退款处理中不能发货");
        }
        if(db.update("UPDATE sh_trade_order SET status='SHIPPED',logistics_no=? WHERE id=? AND status='PAID'",text(body,"logisticsNo",64,"校内当面交易"),id)!=1) throw bad("订单状态已变化，请刷新后重试");
        orderHistory(id,"MEMBER",seller,"SHIP","PAID","SHIPPED",null);
        notice(number(order,"buyer_id"),"ORDER","卖家已发货","卖家已标记发货，请确认收货。","ORDER",id);
        return ok(true);
    }
    @PostMapping("/orders/{id}/confirm-receipt") @Transactional
    public Map<String,Object> receipt(@RequestHeader(value="Authorization",required=false) String auth,@PathVariable long id) {
        Map<String,Object> order=ownedBuyer(auth,id); mustStatus(order,"SHIPPED");
        if(db.update("UPDATE sh_trade_order SET status='COMPLETED' WHERE id=? AND status='SHIPPED'",id)!=1) throw bad("订单状态已变化，请刷新后重试");
        long productId=number(order,"product_id"),buyer=number(order,"buyer_id");
        if(db.update("UPDATE sh_product SET status='SOLD',version=version+1 WHERE id=? AND deleted=0 AND status='LOCKED'",productId)!=1)throw bad("商品库存状态异常，收货未提交，请联系管理员核对");
        audit("MEMBER",buyer,"PRODUCT_TRADE_SOLD","PRODUCT",productId,"result=SUCCESS;from=LOCKED;to=SOLD;orderId="+id);
        orderHistory(id,"MEMBER",number(order,"buyer_id"),"CONFIRM_RECEIPT","SHIPPED","COMPLETED",null);
        notice(number(order,"seller_id"),"ORDER","交易已完成","买家已确认收货。","ORDER",id);
        return ok(true);
    }

    @PostMapping("/refunds") @Transactional
    public Map<String,Object> refund(@RequestHeader(value="Authorization",required=false) String auth,@RequestBody Map<String,Object> body) {
        long buyer=member(auth), orderId=longValue(body,"orderId");
        Map<String,Object> order=one("SELECT * FROM sh_trade_order WHERE id=? AND buyer_id=?",orderId,buyer);
        String status=String.valueOf(order.get("status")), reason=required(body,"reason",500);
        if(!Set.of("PAID","SHIPPED").contains(status)) throw bad("当前订单不能申请退款");
        if(db.update("UPDATE sh_trade_order SET status='REFUNDING' WHERE id=? AND status=?",orderId,status)!=1) throw bad("订单状态已变化，请刷新后重试");
        db.update("INSERT INTO sh_refund_request(order_id,applicant_id,reason,original_order_status,status) VALUES (?,?,?,?, 'PENDING_SELLER')",orderId,buyer,reason,status);
        long refundId=number(one("SELECT id FROM sh_refund_request WHERE order_id=? ORDER BY id DESC LIMIT 1",orderId),"id");
        refundHistory(refundId,"MEMBER",buyer,"CREATE","PENDING_SELLER",reason);
        orderHistory(orderId,"MEMBER",buyer,"REFUND_REQUEST",status,"REFUNDING",refundId);
        notice(number(order,"seller_id"),"REFUND","收到退款申请","买家申请退款，请在售后列表中回应。","ORDER",orderId);
        return ok(true);
    }
    @GetMapping("/refunds/mine")
    public Map<String,Object> myRefunds(@RequestHeader(value="Authorization",required=false) String auth) {
        long m=member(auth);
        return ok(db.queryForList("SELECT r.*,o.seller_id,l.ticket_id FROM sh_refund_request r JOIN sh_trade_order o ON o.id=r.order_id LEFT JOIN sh_refund_ticket l ON l.refund_id=r.id WHERE r.deleted=0 AND (o.buyer_id=? OR o.seller_id=?) ORDER BY r.id DESC",m,m));
    }
    @GetMapping("/orders/{id}/flows")
    public Map<String,Object> orderFlows(@RequestHeader(value="Authorization",required=false) String auth,@PathVariable long id) {
        long m=member(auth); one("SELECT id FROM sh_trade_order WHERE id=? AND deleted=0 AND (buyer_id=? OR seller_id=?)",id,m,m);
        return ok(db.queryForList("SELECT id,flow_no,order_id,type,amount,status,create_time FROM sh_transaction_flow WHERE order_id=? ORDER BY id",id));
    }
    @GetMapping("/refunds/{id}/history")
    public Map<String,Object> memberRefundHistory(@RequestHeader(value="Authorization",required=false) String auth,@PathVariable long id) {
        long m=member(auth); one("SELECT r.id FROM sh_refund_request r JOIN sh_trade_order o ON o.id=r.order_id WHERE r.id=? AND r.deleted=0 AND (o.buyer_id=? OR o.seller_id=?)",id,m,m);
        return ok(db.queryForList("SELECT * FROM sh_refund_history WHERE refund_id=? ORDER BY id",id));
    }
    @GetMapping("/orders/{id}/history")
    public Map<String,Object> orderHistory(@RequestHeader(value="Authorization",required=false) String auth,@PathVariable long id) {
        long member=member(auth); one("SELECT id FROM sh_trade_order WHERE id=? AND deleted=0 AND (buyer_id=? OR seller_id=?)",id,member,member);
        return ok(db.queryForList("SELECT id,actor_type,actor_id,action,from_status,to_status,refund_id,trace_id,create_time FROM sh_order_history WHERE order_id=? ORDER BY id",id));
    }
    @GetMapping("/admin/orders/{id}/history")
    public Map<String,Object> adminOrderHistory(@RequestHeader(value="Authorization",required=false) String auth,@PathVariable long id) {
        admin(auth); one("SELECT id FROM sh_trade_order WHERE id=? AND deleted=0",id);
        return ok(db.queryForList("SELECT * FROM sh_order_history WHERE order_id=? ORDER BY id",id));
    }
    @GetMapping("/admin/refunds/{id}/history")
    public Map<String,Object> adminRefundHistory(@RequestHeader(value="Authorization",required=false) String auth,@PathVariable long id) {
        admin(auth); one("SELECT id FROM sh_refund_request WHERE id=? AND deleted=0",id);
        return ok(db.queryForList("SELECT * FROM sh_refund_history WHERE refund_id=? ORDER BY id",id));
    }
    private void refundHistory(long id,String actorType,long actor,String action,String status,String note) {
        db.update("INSERT INTO sh_refund_history(refund_id,actor_type,actor_id,action,to_status,note) VALUES (?,?,?,?,?,?)",id,actorType,actor,action,status,note);
    }
    @PostMapping("/refunds/{id}/seller-response") @Transactional
    public Map<String,Object> sellerRefundResponse(@RequestHeader(value="Authorization",required=false) String auth,@PathVariable long id,@RequestBody Map<String,Object> body) {
        long seller=member(auth);
        Map<String,Object> r=one("SELECT r.* FROM sh_refund_request r JOIN sh_trade_order o ON o.id=r.order_id WHERE r.id=? AND o.seller_id=? AND r.deleted=0",id,seller);
        String decision=required(body,"decision",10), note=required(body,"note",500);
        if(!Set.of("APPROVE","REJECT").contains(decision)) throw bad("卖家响应无效");
        boolean approve="APPROVE".equals(decision);
        if(db.update("UPDATE sh_refund_request SET status=?,decision_note=? WHERE id=? AND status='PENDING_SELLER'",approve?"APPROVED":"UNDER_SERVICE_REVIEW",note,id)!=1) throw bad("退款申请已处理");
        long orderId=number(r,"order_id");
        Map<String,Object> order=one("SELECT * FROM sh_trade_order WHERE id=?",orderId);
        if(db.update("UPDATE sh_trade_order SET status=? WHERE id=? AND status='REFUNDING'",approve?"REFUNDED":"DISPUTED",orderId)!=1) throw bad("订单状态已变化");
        orderHistory(orderId,"MEMBER",seller,approve?"SELLER_REFUND_APPROVE":"SELLER_REFUND_REJECT","REFUNDING",approve?"REFUNDED":"DISPUTED",id);
        if(approve) {
            completeRefundInventory(order,"MEMBER",seller);
            flow(orderId,"REFUND",order.get("amount"));
        } else {
            createRefundDisputeTicket(r,seller,"卖家回应："+note);
        }
        notice(number(r,"applicant_id"),"REFUND",approve?"卖家已同意退款":"退款已进入争议处理",approve?"模拟退款已完成。":"卖家拒绝退款，系统已创建关联售后工单。","REFUND",id);
        refundHistory(id,"MEMBER",seller,approve?"SELLER_APPROVE":"SELLER_REJECT",approve?"APPROVED":"UNDER_SERVICE_REVIEW",note);
        notice(seller,"REFUND",approve?"同意退款已生效":"退款争议工单已创建",approve?"订单已完成模拟退款。":"您的拒绝回应已保存，争议将由客服处理。","REFUND",id);
        return ok(true);
    }
    private long createRefundDisputeTicket(Map<String,Object> refund,long actor,String note) {
        long id=number(refund,"id");
        String content="退款原因："+refund.get("reason")+"；"+note;
        String boundedContent=content.substring(0,Math.min(content.length(),1000));
        org.springframework.jdbc.support.KeyHolder key=new org.springframework.jdbc.support.GeneratedKeyHolder();
        db.update(connection -> { java.sql.PreparedStatement statement=connection.prepareStatement("INSERT INTO sh_support_ticket(member_id,order_id,subject,content,status) VALUES (?,?,?,?,'WAITING')",java.sql.Statement.RETURN_GENERATED_KEYS); statement.setLong(1,number(refund,"applicant_id")); statement.setLong(2,number(refund,"order_id")); statement.setString(3,"退款争议 #"+id); statement.setString(4,boundedContent); return statement; },key);
        long ticketId=Objects.requireNonNull(key.getKey()).longValue();
        priorities.initialize(ticketId,"退款争议 #"+id,boundedContent,number(refund,"order_id"));
        db.update("INSERT INTO sh_refund_ticket(refund_id,ticket_id) VALUES (?,?)",id,ticketId);
        ticketHistory(ticketId,"MEMBER",actor,"REFUND_DISPUTE",null,"WAITING",note);
        return ticketId;
    }
    @PostMapping("/refunds/{id}/dispute") @Transactional
    public Map<String,Object> buyerRefundDispute(@RequestHeader(value="Authorization",required=false) String auth,@PathVariable long id,@RequestBody Map<String,Object> body) {
        long buyer=member(auth); String note=required(body,"note",500);
        Map<String,Object> refund=one("SELECT * FROM sh_refund_request WHERE id=? AND applicant_id=? AND deleted=0",id,buyer);
        if(db.update("UPDATE sh_refund_request SET status='UNDER_SERVICE_REVIEW' WHERE id=? AND status='PENDING_SELLER'",id)!=1) throw bad("退款已响应或已进入争议处理，请刷新");
        if(db.update("UPDATE sh_trade_order SET status='DISPUTED' WHERE id=? AND status='REFUNDING'",refund.get("order_id"))!=1) throw bad("订单状态已变化");
        orderHistory(number(refund,"order_id"),"MEMBER",buyer,"REFUND_DISPUTE","REFUNDING","DISPUTED",id);
        long ticketId=createRefundDisputeTicket(refund,buyer,"买家请求介入："+note);
        refundHistory(id,"MEMBER",buyer,"BUYER_DISPUTE","UNDER_SERVICE_REVIEW",note);
        Map<String,Object> order=one("SELECT buyer_id,seller_id FROM sh_trade_order WHERE id=?",refund.get("order_id"));
        for(String field:List.of("buyer_id","seller_id")) notice(number(order,field),"REFUND","买家已请求客服介入","退款争议已创建工单 #"+ticketId+"，请等待客服受理。","REFUND",id);
        return ok(Map.of("ticketId",ticketId));
    }
    @PostMapping("/reports") @Transactional
    public Map<String,Object> report(@RequestHeader(value="Authorization",required=false) String auth,@RequestBody Map<String,Object> body) {
        long reporter=member(auth), targetId=longValue(body,"targetId");
        String type=text(body,"targetType",24,"PRODUCT"), reason=required(body,"reason",500);
        if(targetId<1 || !Set.of("PRODUCT","USER").contains(type)) throw bad("举报对象类型或编号无效");
        if("PRODUCT".equals(type)) {
            Map<String,Object> product=one("SELECT seller_id FROM sh_product WHERE id=? AND deleted=0",targetId);
            if(number(product,"seller_id")==reporter) throw bad("不能举报自己的商品");
        } else {
            if(targetId==reporter) throw bad("不能举报自己");
            one("SELECT id FROM sh_member WHERE id=? AND deleted=0",targetId);
        }
        db.update("INSERT INTO sh_report(target_type,target_id,reporter_id,reason,status) VALUES (?,?,?,?, 'SUBMITTED')",type,targetId,reporter,reason);
        return ok(true);
    }
    @GetMapping("/reports/mine") public Map<String,Object> myReports(@RequestHeader(value="Authorization",required=false) String auth) { return ok(db.queryForList("SELECT * FROM sh_report WHERE reporter_id=? AND deleted=0 ORDER BY id DESC",member(auth))); }
    @PostMapping("/appeals") @Transactional
    public Map<String,Object> appeal(@RequestHeader(value="Authorization",required=false) String auth,@RequestBody Map<String,Object> body) {
        long m=member(auth), reportId=longValue(body,"reportId");
        Map<String,Object> report=one("SELECT * FROM sh_report WHERE id=? AND deleted=0 FOR UPDATE",reportId);
        boolean reporter=number(report,"reporter_id")==m;
        boolean targetOwner="PRODUCT".equals(report.get("target_type"))
                ? number(one("SELECT seller_id FROM sh_product WHERE id=?",report.get("target_id")),"seller_id")==m
                : "USER".equals(report.get("target_type")) && number(report,"target_id")==m;
        if(!reporter && !targetOwner) throw new ResponseStatusException(HttpStatus.NOT_FOUND,"记录不存在或无权申诉");
        if(!(targetOwner && "UPHELD".equals(report.get("status"))) && !(reporter && "REJECTED".equals(report.get("status")))) throw bad("当前复核结论不支持此身份申诉");
        if(!db.queryForList("SELECT id FROM sh_appeal WHERE report_id=? AND applicant_id=? AND status='PENDING' FOR UPDATE",reportId,m).isEmpty()) throw bad("已有待处理申诉");
        db.update("INSERT INTO sh_appeal(report_id,applicant_id,reason,status) VALUES (?,?,?,'PENDING')",reportId,m,required(body,"reason",1000));
        return ok(true);
    }
    @GetMapping("/reports/penalties")
    public Map<String,Object> penalties(@RequestHeader(value="Authorization",required=false) String auth) {
        long member=member(auth);
        return ok(db.queryForList("SELECT r.* FROM sh_report r LEFT JOIN sh_product p ON r.target_type='PRODUCT' AND p.id=r.target_id WHERE r.deleted=0 AND r.status='UPHELD' AND ((r.target_type='PRODUCT' AND p.seller_id=?) OR (r.target_type='USER' AND r.target_id=?)) ORDER BY r.id DESC",member,member));
    }
    @GetMapping("/appeals/mine") public Map<String,Object> myAppeals(@RequestHeader(value="Authorization",required=false) String auth) { return ok(db.queryForList("SELECT * FROM sh_appeal WHERE applicant_id=? ORDER BY id DESC",member(auth))); }
    @PostMapping("/tickets") @Transactional
    public Map<String,Object> ticket(@RequestHeader(value="Authorization",required=false) String auth,@RequestBody Map<String,Object> body) {
        long m=member(auth); Object orderId=null;
        if(body.get("orderId")!=null) { long id=longValue(body,"orderId"); one("SELECT id FROM sh_trade_order WHERE id=? AND deleted=0 AND (buyer_id=? OR seller_id=?)",id,m,m); orderId=id; }
        org.springframework.jdbc.support.KeyHolder key=new org.springframework.jdbc.support.GeneratedKeyHolder();
        final Object relatedOrder=orderId;
        String subject=required(body,"subject",120),content=required(body,"content",1000);
        db.update(connection -> { java.sql.PreparedStatement statement=connection.prepareStatement("INSERT INTO sh_support_ticket(member_id,order_id,subject,content,status) VALUES (?,?,?,?,'WAITING')",java.sql.Statement.RETURN_GENERATED_KEYS); statement.setLong(1,m); statement.setObject(2,relatedOrder); statement.setString(3,subject); statement.setString(4,content); return statement; },key);
        long id=Objects.requireNonNull(key.getKey()).longValue();
        priorities.initialize(id,subject,content,relatedOrder==null?null:((Number)relatedOrder).longValue());
        ticketHistory(id,"MEMBER",m,"CREATE",null,"WAITING","用户提交工单");
        return ok(one("SELECT * FROM sh_support_ticket WHERE id=?",id));
    }
    @GetMapping("/tickets/{id}/history")
    public Map<String,Object> memberTicketHistory(@RequestHeader(value="Authorization",required=false) String auth,@PathVariable long id) {
        one("SELECT id FROM sh_support_ticket WHERE id=? AND member_id=? AND deleted=0",id,member(auth));
        return ok(db.queryForList("SELECT * FROM sh_ticket_history WHERE ticket_id=? ORDER BY id",id));
    }
    @GetMapping("/tickets/mine") public Map<String,Object> myTickets(@RequestHeader(value="Authorization",required=false) String auth) { return ok(db.queryForList(ticketListSelect()+" WHERE t.member_id=? AND t.deleted=0"+ticketListOrder(),member(auth))); }
    @GetMapping("/notices") public Map<String,Object> notices(@RequestHeader(value="Authorization",required=false) String auth) { return ok(db.queryForList("SELECT * FROM sh_notice WHERE member_id=? AND deleted=0 ORDER BY id DESC",member(auth))); }
    @PostMapping("/notices/{id}/read") public Map<String,Object> readNotice(@RequestHeader(value="Authorization",required=false) String auth,@PathVariable long id) { db.update("UPDATE sh_notice SET read_status=1 WHERE id=? AND member_id=?",id,member(auth)); return ok(true); }
    @GetMapping("/faq") public Map<String,Object> faq() { return ok(db.queryForList("SELECT id,question,answer,keywords FROM sh_faq WHERE enabled=1 ORDER BY sort_order,id")); }
    @PostMapping("/faq/ask") public Map<String,Object> askFaq(@RequestBody Map<String,Object> body) {
        String question = required(body,"question",200).toLowerCase(Locale.ROOT);
        List<Map<String,Object>> items = db.queryForList("SELECT id,question,answer,keywords FROM sh_faq WHERE enabled=1 ORDER BY sort_order,id");
        for (Map<String,Object> item : items) for (String keyword : String.valueOf(item.get("keywords")).toLowerCase(Locale.ROOT).split("\\s+")) if (!keyword.isBlank() && question.contains(keyword)) return ok(Map.of("matched",true,"question",item.get("question"),"answer",item.get("answer")));
        return ok(Map.of("matched",false,"answer","暂未找到匹配的自助答案。你可以提交客服工单，管理员会继续处理。"));
    }
    @GetMapping("/chats/mine") public Map<String,Object> chats(@RequestHeader(value="Authorization",required=false) String auth) { long m=member(auth); return ok(db.queryForList("SELECT c.id,c.sender_id,c.receiver_id,c.product_id,c.content,c.read_status,c.create_time,p.nickname AS peer_nickname FROM sh_chat_message c LEFT JOIN sh_member p ON p.id=CASE WHEN c.sender_id=? THEN c.receiver_id ELSE c.sender_id END AND p.deleted=0 WHERE c.sender_id=? OR c.receiver_id=? ORDER BY c.id DESC",m,m,m)); }
    @PostMapping("/chats") public Map<String,Object> sendChat(@RequestHeader(value="Authorization",required=false) String auth,@RequestBody Map<String,Object> body) {
        long sender=member(auth), receiver=longValue(body,"receiverId");
        if(sender==receiver) throw bad("不能给自己发送消息");
        one("SELECT id FROM sh_member WHERE id=? AND status=0 AND deleted=0",receiver);
        Long productId=body.get("productId")==null?null:longValue(body,"productId");
        if(productId!=null) {
            Map<String,Object> product=one("SELECT seller_id FROM sh_product WHERE id=? AND deleted=0",productId);
            long seller=number(product,"seller_id");
            if(seller!=sender && seller!=receiver) throw new ResponseStatusException(HttpStatus.NOT_FOUND,"商品不存在或与本次会话无关");
        }
        db.update("INSERT INTO sh_chat_message(sender_id,receiver_id,product_id,content,read_status) VALUES (?,?,?,?,0)",sender,receiver,productId,required(body,"content",1000));
        return ok(true);
    }
    @PostMapping("/chats/{id}/read") public Map<String,Object> readChat(@RequestHeader(value="Authorization",required=false) String auth,@PathVariable long id) { db.update("UPDATE sh_chat_message SET read_status=1 WHERE id=? AND receiver_id=?",id,member(auth)); return ok(true); }

    @GetMapping("/admin/overview") public Map<String,Object> overview(@RequestHeader(value="Authorization",required=false) String auth) { admin(auth); return ok(Map.of("products", count("sh_product"),"orders",count("sh_trade_order"),"members",count("sh_member"),"pendingReports",countWhere("sh_report","status='SUBMITTED'"),"openTickets",countWhere("sh_support_ticket","status<>'CLOSED'"),"pendingRefunds",countWhere("sh_refund_request","status='PENDING_ADMIN_DECISION'"))); }
    @GetMapping("/admin/members") public Map<String,Object> members(@RequestHeader(value="Authorization",required=false) String auth) { admin(auth); return ok(db.queryForList("SELECT id,username,nickname,status,create_time,update_time FROM sh_member WHERE deleted=0 ORDER BY id DESC")); }
    @PostMapping("/admin/members/{id}/status") @Transactional
    public Map<String,Object> memberStatus(@RequestHeader(value="Authorization",required=false) String auth,@PathVariable long id,@RequestBody Map<String,Object> body) {
        long actor=admin(auth); int status=integer(body,"status",-1);
        if(status!=0&&status!=1)throw bad("status 只能为 0 或 1");
        if(db.update("UPDATE sh_member SET status=? WHERE id=? AND deleted=0",status,id)==0)throw bad("会员不存在");
        audit(actor,status==0?"MEMBER_ENABLE":"MEMBER_DISABLE","MEMBER",id,status==0?"恢复会员账户":"停用会员账户");
        afterCommit(() -> memberSessions.entrySet().removeIf(entry -> entry.getValue()==id));
        return ok(true);
    }
    @GetMapping("/admin/products") public Map<String,Object> adminProducts(@RequestHeader(value="Authorization",required=false) String auth) { admin(auth); return ok(db.queryForList("SELECT * FROM sh_product WHERE deleted=0 ORDER BY id DESC")); }
    @GetMapping("/admin/reports") public Map<String,Object> reports(@RequestHeader(value="Authorization",required=false) String auth) { admin(auth); return ok(db.queryForList("SELECT r.* FROM sh_report r WHERE r.deleted=0 AND (NOT ("+reportHistoryEligible("r")+") OR "+visibleHistory("REPORT","r.id")+") ORDER BY r.id DESC")); }
    @PostMapping("/admin/members/{id}/review") @Transactional
    public Map<String,Object> reviewMemberReport(@RequestHeader(value="Authorization",required=false) String auth,@PathVariable long id,@RequestBody Map<String,Object> body) {
        long reviewer=admin(auth), reportId=longValue(body,"reportId");
        String action=required(body,"action",20);
        String next=switch(action) {case "START_REVIEW" -> "REVIEWING";case "WARN" -> "UPHELD";case "REJECT" -> "REJECTED";default -> throw bad("不支持的用户举报复核动作");};
        one("SELECT id FROM sh_member WHERE id=? AND deleted=0",id);
        Map<String,Object> report=one("SELECT * FROM sh_report WHERE id=? AND target_type='USER' AND target_id=? AND deleted=0 FOR UPDATE",reportId,id);
        String current=String.valueOf(report.get("status"));
        if(!Set.of("SUBMITTED","REVIEWING").contains(current) || ("START_REVIEW".equals(action)&&!"SUBMITTED".equals(current))) throw bad("举报已复核或状态不支持此操作");
        String note=required(body,"reviewNote",500);
        if(db.update("UPDATE sh_report SET status=?,review_note=?,reviewer_id=? WHERE id=? AND status=?",next,note,reviewer,reportId,current)!=1) throw bad("举报状态已变化，请刷新后重试");
        if("WARN".equals(action)) notice(id,"REPORT","账户行为警示","用户举报 #"+reportId+" 已核实，请查看复核说明。你可在处罚记录中提出申诉。","REPORT",reportId);
        notice(number(report,"reporter_id"),"REPORT","举报复核进度已更新","举报 #"+reportId+" 状态："+next,"REPORT",reportId);
        audit(reviewer,"USER_REPORT_"+action,"REPORT",reportId,note);
        return ok(true);
    }
    @PostMapping("/admin/products/{id}/spot-check") @Transactional(isolation=Isolation.READ_COMMITTED)
    public Map<String,Object> spotCheck(@RequestHeader(value="Authorization",required=false) String auth,@PathVariable long id,@RequestBody Map<String,Object> body) {
        long actor=admin(auth);
        permissions.require(String.valueOf(one("SELECT role FROM sh_admin WHERE id=? FOR UPDATE",actor).get("role")),"product:read");
        String action=required(body,"action",20);
        if(!Set.of("APPROVE","OFF_SHELF").contains(action))throw bad("抽检动作仅支持通过或下架");
        String note=required(body,"reviewNote",500),key=required(body,"requestId",36);
        try { if(!UUID.fromString(key).toString().equals(key))throw new IllegalArgumentException(); }
        catch(IllegalArgumentException invalid){throw bad("requestId 必须为标准 UUID");}
        Map<String,Object> product=one("SELECT * FROM sh_product WHERE id=? AND deleted=0 FOR UPDATE",id);
        String requestKey=actor+":"+key;
        List<Map<String,Object>> prior=db.queryForList("SELECT * FROM sh_report WHERE request_key=? FOR UPDATE",requestKey);
        String next="OFF_SHELF".equals(action)?"UPHELD":"CLOSED";
        if(!prior.isEmpty()){
            Map<String,Object> record=prior.get(0);
            if(number(record,"target_id")!=id || !note.equals(record.get("review_note")) || !action.equals(record.get("reason")))throw bad("同一抽检请求标识不能更换商品或结论");
            return ok(record);
        }
        if(!Set.of("ON_SALE","OFF_SHELF").contains(product.get("status")))throw bad("交易中的商品不能直接抽检处置，请通过关联争议处理");
        if("APPROVE".equals(action)&&!"ON_SALE".equals(product.get("status")))throw bad("抽检通过不能恢复已下架商品，请走原处罚申诉流程");
        db.update("INSERT INTO sh_report(target_type,target_id,reporter_id,reason,status,review_note,reviewer_id,source,source_actor_id,request_key) VALUES ('PRODUCT',?,0,?,?,?,?, 'STAFF_CHECK',?,?)",id,action,next,note,actor,actor,requestKey);
        Map<String,Object> record=one("SELECT * FROM sh_report WHERE request_key=?",requestKey);
        if("OFF_SHELF".equals(action)){
            db.update("UPDATE sh_product SET status='OFF_SHELF',version=version+1 WHERE id=?",id);
            notice(number(product,"seller_id"),"REPORT","商品因管理员抽检被下架",note+"；可在处罚记录中提交申诉。","REPORT",number(record,"id"));
        }
        audit(actor,"PRODUCT_CHECK_"+action,"REPORT",number(record,"id"),"result=SUCCESS;productId="+id+";"+note);
        return ok(record);
    }
    @PostMapping("/admin/products/{id}/review") @Transactional
    public Map<String,Object> review(@RequestHeader(value="Authorization",required=false) String auth,@PathVariable long id,@RequestBody Map<String,Object> body) {
        long a=admin(auth);String action=required(body,"action",20);
        String next=switch(action){case "START_REVIEW" -> "REVIEWING";case "OFF_SHELF" -> "UPHELD";case "REJECT" -> "REJECTED";default -> throw bad("不支持的复核动作");};
        Map<String,Object> product=one("SELECT * FROM sh_product WHERE id=? AND deleted=0 FOR UPDATE",id);
        long reportId=longValue(body,"reportId");
        Map<String,Object> report=one("SELECT * FROM sh_report WHERE id=? AND target_type='PRODUCT' AND target_id=? AND deleted=0 FOR UPDATE",reportId,id);
        String current=String.valueOf(report.get("status"));
        if(!Set.of("SUBMITTED","REVIEWING").contains(current) || ("START_REVIEW".equals(action)&&!"SUBMITTED".equals(current))) throw bad("举报已复核或状态不支持此操作");
        String note=productReviewNote(action,body);
        if("OFF_SHELF".equals(action)) {
            if(!Set.of("ON_SALE","OFF_SHELF").contains(product.get("status"))) throw bad("交易中的商品不能直接下架，请通过关联争议处理");
            db.update("UPDATE sh_product SET status='OFF_SHELF',version=version+1 WHERE id=?",id);
            notice(number(product,"seller_id"),"REPORT","RULE_HIT".equals(report.get("source"))?"商品因规则复核被下架":"商品因举报被下架","商品 #"+id+" 已下架，原因："+note+"；可在处罚记录中提交申诉。","REPORT",reportId);
        }
        db.update("UPDATE sh_report SET status=?,review_note=?,reviewer_id=? WHERE id=?",next,note,a,reportId);
        if(number(report,"reporter_id")>0)notice(number(report,"reporter_id"),"REPORT","举报复核进度已更新","举报 #"+reportId+" 状态："+next,"REPORT",reportId);
        audit(a,"REPORT_"+action,"REPORT",reportId,note);return ok(true);
    }
    @GetMapping("/admin/refunds") public Map<String,Object> refunds(@RequestHeader(value="Authorization",required=false) String auth) { admin(auth); return ok(db.queryForList("SELECT * FROM sh_refund_request WHERE deleted=0 ORDER BY id DESC")); }
    @PostMapping("/admin/refunds/{id}/decision") @Transactional
    public Map<String,Object> refundDecision(@RequestHeader(value="Authorization",required=false) String auth,@PathVariable long id,@RequestBody Map<String,Object> body) {
        Map<String,Object> account=staffAccount(auth); long actor=number(account,"id"); String role=String.valueOf(account.get("role"));
        Map<String,Object> refund=one("SELECT * FROM sh_refund_request WHERE id=?",id);
        if(!"PENDING_ADMIN_DECISION".equals(refund.get("status"))) throw bad("退款已处理");
        String decision=required(body,"decision",10), note=text(body,"decisionNote",500,"");
        if(!Set.of("APPROVE","REJECT").contains(decision)) throw bad("不支持的退款审批结果");
        boolean approve="APPROVE".equals(decision);
        if(db.update("UPDATE sh_refund_request SET status=?,decision_note=?,decider_id=? WHERE id=? AND status='PENDING_ADMIN_DECISION'",approve?"APPROVED":"REJECTED",note,actor,id)!=1) throw bad("退款已由其他请求处理");
        long orderId=number(refund,"order_id");
        Map<String,Object> order=one("SELECT * FROM sh_trade_order WHERE id=? FOR UPDATE",orderId);
        String from=String.valueOf(order.get("status")), to=approve?"REFUNDED":String.valueOf(refund.get("original_order_status"));
        if(db.update("UPDATE sh_trade_order SET status=? WHERE id=? AND status IN ('REFUNDING','DISPUTED')",to,orderId)!=1) throw bad("订单状态已变化，不能完成退款终审");
        orderHistory(orderId,role,actor,approve?"ADMIN_REFUND_APPROVE":"ADMIN_REFUND_REJECT",from,to,id);
        if(approve) { completeRefundInventory(order,role,actor); flow(orderId,"REFUND",order.get("amount")); }
        notice(number(refund,"applicant_id"),"REFUND",approve?"退款申请已批准":"退款申请未批准",approve?"管理员已批准您的退款申请。":"管理员未批准您的退款申请，订单已恢复。","REFUND",id);
        notice(number(order,"seller_id"),"REFUND",approve?"退款终审已批准":"退款终审已驳回",approve?"管理员已批准退款，订单已完成模拟退款。":"管理员已驳回退款，订单已恢复原状态。","REFUND",id);
        refundHistory(id,role,actor,approve?"ADMIN_APPROVE":"ADMIN_REJECT",approve?"APPROVED":"REJECTED",note);
        audit(actor,approve?"REFUND_APPROVE":"REFUND_REJECT","REFUND",id,note);
        return ok(true);
    }
    @GetMapping("/admin/tickets") public Map<String,Object> tickets(@RequestHeader(value="Authorization",required=false) String auth) {
        Map<String,Object> account=staffAccount(auth);
        if("SERVICE".equals(account.get("role"))) return ok(db.queryForList(ticketListSelect()+" WHERE t.deleted=0 AND "+visibleHistory("TICKET","t.id")+" AND ((t.status='WAITING' AND t.handler_id IS NULL) OR t.handler_id=?)"+ticketListOrder(),number(account,"id")));
        return ok(db.queryForList(ticketListSelect()+" WHERE t.deleted=0 AND "+visibleHistory("TICKET","t.id")+ticketListOrder()));
    }
    private String ticketListSelect(){return priorities.enabled()?"SELECT t.*,COALESCE(p.priority,'NORMAL') AS priority,p.suggested_priority,p.suggestion_reason,p.manually_adjusted,p.updated_by AS priority_updated_by,p.update_time AS priority_update_time FROM sh_support_ticket t LEFT JOIN sh_ticket_priority p ON p.ticket_id=t.id":"SELECT t.* FROM sh_support_ticket t";}
    private String ticketListOrder(){return " ORDER BY "+(priorities.enabled()?"FIELD(COALESCE(p.priority,'NORMAL'),'HIGH','NORMAL','LOW'),":"")+"FIELD(t.status,'WAITING','ESCALATED','PROCESSING','RESOLVED','CLOSED'),t.id DESC";}
    Map<String,Object> recommendTicketPriority(long id,String subject,String content){return priorities.recommendExisting(id,subject,content);}
    TicketPriorityPolicy.Advice priorityAdvice(String subject,String content,Long orderId){return priorities.advice(subject,content,orderId);}
    @GetMapping("/admin/tickets/{id}/history")
    public Map<String,Object> staffTicketHistory(@RequestHeader(value="Authorization",required=false) String auth,@PathVariable long id) {
        Map<String,Object> account=staffAccount(auth);
        if("SERVICE".equals(account.get("role"))) one("SELECT id FROM sh_support_ticket WHERE id=? AND deleted=0 AND ((status='WAITING' AND handler_id IS NULL) OR handler_id=?)",id,number(account,"id"));
        else one("SELECT id FROM sh_support_ticket WHERE id=? AND deleted=0",id);
        return ok(db.queryForList("SELECT * FROM sh_ticket_history WHERE ticket_id=? ORDER BY id",id));
    }
    @PostMapping("/admin/tickets/{id}/handle") @Transactional
    public Map<String,Object> handleTicket(@RequestHeader(value="Authorization",required=false) String auth,@PathVariable long id,@RequestBody Map<String,Object> body) {
        Map<String,Object> account=lockedStaffAccount(auth); long a=number(account,"id"); String role=String.valueOf(account.get("role"));
        Map<String,Object> t=one("SELECT * FROM sh_support_ticket WHERE id=? AND deleted=0 FOR UPDATE",id);
        String action=required(body,"action",30), current=String.valueOf(t.get("status"));
        String permission=switch(action) {case "START_PROCESSING" -> "ticket:accept";case "ESCALATE" -> "ticket:escalate";case "RESOLVE" -> "ticket:resolve";case "CLOSE" -> "ticket:close";default -> "UNMAPPED";};
        permissions.require(role,number(account,"id"),permission);
        boolean service="SERVICE".equals(role);
        if(service && "ESCALATED".equals(current)) throw new ResponseStatusException(HttpStatus.FORBIDDEN,"已上报工单必须由管理员处理");
        if(service && !"WAITING".equals(current) && !Objects.equals(t.get("handler_id"),a)) throw new ResponseStatusException(HttpStatus.FORBIDDEN,"只能处理本人受理的工单");
        String next=switch(action) {
            case "START_PROCESSING" -> "WAITING".equals(current)?"PROCESSING":null;
            case "ESCALATE" -> "PROCESSING".equals(current)?"ESCALATED":null;
            case "RESOLVE" -> Set.of("PROCESSING","ESCALATED").contains(current)?"RESOLVED":null;
            case "CLOSE" -> "RESOLVED".equals(current)?"CLOSED":null;
            default -> null;
        };
        if(next==null) throw bad("工单状态不能这样流转");
        List<Map<String,Object>> relatedRefunds=db.queryForList("SELECT r.id,r.status FROM sh_refund_ticket l JOIN sh_refund_request r ON r.id=l.refund_id WHERE l.ticket_id=?",id);
        if(!relatedRefunds.isEmpty()) {
            Map<String,Object> refund=relatedRefunds.get(0);
            if("RESOLVE".equals(action) && !Set.of("APPROVED","REJECTED").contains(refund.get("status"))) throw bad("退款争议必须先完成管理员终审");
            if("ESCALATE".equals(action) && db.update("UPDATE sh_refund_request SET status='PENDING_ADMIN_DECISION' WHERE id=? AND status='UNDER_SERVICE_REVIEW'",refund.get("id"))!=1) throw bad("退款状态不允许上报");
            if("ESCALATE".equals(action)) refundHistory(number(refund,"id"),role,a,"ESCALATE","PENDING_ADMIN_DECISION",required(body,"handlingNote",1000));
            if("ESCALATE".equals(action)) {
                Map<String,Object> participants=one("SELECT o.buyer_id,o.seller_id FROM sh_refund_request r JOIN sh_trade_order o ON o.id=r.order_id WHERE r.id=?",refund.get("id"));
                for(String field:List.of("buyer_id","seller_id")) notice(number(participants,field),"REFUND","退款争议已上报","客服已提交退款争议终审，请等待管理员处理。","REFUND",number(refund,"id"));
            }
        }
        String note=required(body,"handlingNote",1000);
        if(db.update("UPDATE sh_support_ticket SET status=?,handler_id=?,handling_note=? WHERE id=? AND status=?",next,a,note,id,current)!=1) throw bad("工单已由其他请求处理，请刷新");
        ticketHistory(id,role,a,action,current,next,note);
        notice(number(t,"member_id"),"TICKET","客服工单状态已更新","工单 #"+id+" 已更新为 "+next+"，请查看处理历史。","TICKET",id);
        audit(a,"TICKET_"+action,"TICKET",id,note); return ok(true);
    }
    private void ticketHistory(long id,String actorType,long actor,String action,String from,String to,String note) {
        db.update("INSERT INTO sh_ticket_history(ticket_id,actor_type,actor_id,action,from_status,to_status,note) VALUES (?,?,?,?,?,?,?)",id,actorType,actor,action,from,to,note);
    }
    @GetMapping("/admin/audits") public Map<String,Object> audits(@RequestHeader(value="Authorization",required=false) String auth) { admin(auth); return ok(db.queryForList("SELECT * FROM sh_audit_log ORDER BY id DESC LIMIT 200")); }
    private String visibleHistory(String type,String idColumn) {
        return "NOT EXISTS (SELECT 1 FROM sh_audit_log h WHERE h.biz_type='"+type+"' AND h.biz_id="+idColumn+" AND h.action='ADMIN_HISTORY_ARCHIVE')";
    }
    private String reportHistoryEligible(String alias) {
        return alias+".status IN ('CLOSED','REJECTED') AND NOT EXISTS (SELECT 1 FROM sh_appeal a WHERE a.report_id="+alias+".id AND a.status='PENDING')";
    }
    @PostMapping("/admin/history/{kind}/{id}/archive") @Transactional
    public Map<String,Object> archiveHistory(@RequestHeader(value="Authorization",required=false) String auth,@PathVariable String kind,@PathVariable long id) {
        var actor=lockedStaffAccount(auth);
        if(!"SUPER_ADMIN".equals(actor.get("role")))throw new ResponseStatusException(HttpStatus.FORBIDDEN,"仅总管可移除历史记录");
        String type=switch(kind) {
            case "reports" -> {
                one("SELECT id FROM sh_report WHERE id=? AND deleted=0 FOR UPDATE",id);
                if(db.queryForList("SELECT r.id FROM sh_report r WHERE r.id=? AND "+reportHistoryEligible("r"),id).isEmpty())
                    throw bad("举报未结束、处罚仍有效或存在待审申诉");
                yield "REPORT";
            }
            case "appeals" -> {
                var row=one("SELECT status FROM sh_appeal WHERE id=? FOR UPDATE",id);
                if(!Set.of("APPROVED","REJECTED").contains(row.get("status")))throw bad("待审申诉不能移除");
                yield "APPEAL";
            }
            case "tickets" -> {
                var row=one("SELECT status FROM sh_support_ticket WHERE id=? AND deleted=0 FOR UPDATE",id);
                if(!"CLOSED".equals(row.get("status")))throw bad("请先关闭工单");
                yield "TICKET";
            }
            default -> throw bad("不支持的记录类型");
        };
        if(db.queryForList("SELECT id FROM sh_audit_log WHERE biz_type=? AND biz_id=? AND action='ADMIN_HISTORY_ARCHIVE'",type,id).isEmpty())
            audit("SUPER_ADMIN",number(actor,"id"),"ADMIN_HISTORY_ARCHIVE",type,id,"移出管理端历史列表");
        return ok(true);
    }
    @GetMapping("/admin/appeals") public Map<String,Object> appeals(@RequestHeader(value="Authorization",required=false) String auth) { admin(auth); return ok(db.queryForList("SELECT a.* FROM sh_appeal a WHERE "+visibleHistory("APPEAL","a.id")+" ORDER BY FIELD(a.status,'PENDING','APPROVED','REJECTED'),a.id DESC")); }
    @PostMapping("/admin/appeals/{id}/decision") @Transactional
    public Map<String,Object> appealDecision(@RequestHeader(value="Authorization",required=false) String auth,@PathVariable long id,@RequestBody Map<String,Object> body) {
        long a=admin(auth);Map<String,Object> initial=one("SELECT * FROM sh_appeal WHERE id=?",id);
        Map<String,Object> initialReport=one("SELECT * FROM sh_report WHERE id=?",initial.get("report_id"));
        boolean productReport="PRODUCT".equals(initialReport.get("target_type"));
        Map<String,Object> product=productReport ? one("SELECT * FROM sh_product WHERE id=? FOR UPDATE",initialReport.get("target_id")) : null;
        Map<String,Object> report=one("SELECT * FROM sh_report WHERE id=? FOR UPDATE",initial.get("report_id"));
        Map<String,Object> appeal=one("SELECT * FROM sh_appeal WHERE id=? FOR UPDATE",id);
        if(!"PENDING".equals(appeal.get("status")))throw bad("申诉已处理");
        String decision=required(body,"decision",10);if(!Set.of("APPROVE","REJECT").contains(decision))throw bad("审批结果无效");
        boolean approve="APPROVE".equals(decision);
        boolean targetOwner=number(appeal,"applicant_id")== (productReport ? number(product,"seller_id") : number(report,"target_id"));
        String note=required(body,"decisionNote",1000);
        if(approve) {
            if(targetOwner) {
                if(!"UPHELD".equals(report.get("status")))throw bad("处罚状态已变化");
                db.update("UPDATE sh_report SET status='CLOSED' WHERE id=?",report.get("id"));
                if(productReport && db.queryForList("SELECT id FROM sh_report WHERE target_type='PRODUCT' AND target_id=? AND status='UPHELD' AND deleted=0 FOR UPDATE",product.get("id")).isEmpty())
                    db.update("UPDATE sh_product SET status='ON_SALE',version=version+1 WHERE id=? AND status='OFF_SHELF'",product.get("id"));
            } else {
                if(!"REJECTED".equals(report.get("status")))throw bad("举报状态已变化");
                db.update("UPDATE sh_report SET status='REVIEWING' WHERE id=?",report.get("id"));
            }
        }
        db.update("UPDATE sh_appeal SET status=?,decision_note=?,decider_id=? WHERE id=?",approve?"APPROVED":"REJECTED",note,a,id);
        notice(number(appeal,"applicant_id"),"APPEAL",approve?"申诉已通过":"申诉未通过",approve?(targetOwner?(productReport?"对应处罚已撤销；无其他有效处罚时商品恢复在售。":"对应账户警示已撤销。"):"举报已重新进入复核。"):"原复核结论维持。","APPEAL",id);
        audit(a,approve?"APPEAL_APPROVE":"APPEAL_REJECT","APPEAL",id,note);return ok(true);
    }

    private void orderHistory(long order,String actorType,long actor,String action,String from,String to,Long refund) {
        String trace=UUID.randomUUID().toString(), ip="SYSTEM";
        if(RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
            Object existing=attributes.getRequest().getAttribute("market.orderTraceId");
            if(existing!=null) trace=String.valueOf(existing); else attributes.getRequest().setAttribute("market.orderTraceId",trace);
            ip=attributes.getRequest().getRemoteAddr();
            if(attributes.getResponse()!=null) attributes.getResponse().setHeader("X-Trace-Id",trace);
        }
        db.update("INSERT INTO sh_order_history(order_id,actor_type,actor_id,action,from_status,to_status,refund_id,trace_id,remote_ip) VALUES (?,?,?,?,?,?,?,?,?)",order,actorType,actor,action,from,to,refund,trace,ip);
    }
    private void notice(long member,String type,String title,String content,String bizType,long bizId){db.update("INSERT INTO sh_notice(member_id,type,title,content,biz_type,biz_id,read_status) VALUES (?,?,?,?,?,?,0)",member,type,title,content,bizType,bizId);}
    private void scanProductRules(long id){
        ProductReviewRules.Hit hit=reviewRules.scan(id);
        if(hit!=null)audit("SYSTEM",0,"PRODUCT_RULE_HIT","REPORT",hit.reportId(),"result=REVIEW_REQUIRED;productId="+id);
    }
    private void audit(long actor,String action,String bizType,long bizId,String detail) {
        String role=String.valueOf(one("SELECT role FROM sh_admin WHERE id=?",actor).get("role"));
        audit(role,actor,action,bizType,bizId,detail);
    }
    private void audit(String role,long actor,String action,String bizType,long bizId,String detail) {
        String trace=UUID.randomUUID().toString(), ip="unknown";
        if(RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
            Object existing=attributes.getRequest().getAttribute("market.orderTraceId");
            if(existing!=null)trace=String.valueOf(existing);else attributes.getRequest().setAttribute("market.orderTraceId",trace);
            ip=attributes.getRequest().getRemoteAddr();
            if(attributes.getResponse()!=null)attributes.getResponse().setHeader("X-Trace-Id",trace);
        }
        String suffix=";trace="+trace+";ip="+ip;
        String summary=detail.substring(0,Math.min(detail.length(),1000-suffix.length()))+suffix;
        db.update("INSERT INTO sh_audit_log(actor_type,actor_id,action,biz_type,biz_id,detail) VALUES (?,?,?,?,?,?)",role,actor,action,bizType,bizId,summary);
    }
    private static void afterCommit(Runnable action) {
        if(org.springframework.transaction.support.TransactionSynchronizationManager.isSynchronizationActive()) {
            org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(new org.springframework.transaction.support.TransactionSynchronization() {
                @Override public void afterCommit() { action.run(); }
            });
        } else action.run();
    }
    private void flow(long orderId,String type,Object amount){db.update("INSERT INTO sh_transaction_flow(flow_no,order_id,type,amount,status) VALUES (?,?,?,?, 'SUCCESS')","FL"+NO_FORMAT.format(LocalDateTime.now())+UUID.randomUUID().toString().replace("-","").substring(0,12),orderId,type,amount);}
    private void completeRefundInventory(Map<String,Object> order,String actorType,long actor) {
        long productId=number(order,"product_id");
        if(db.update("UPDATE sh_product SET status='OFF_SHELF',version=version+1 WHERE id=? AND deleted=0 AND status='LOCKED'",productId)!=1)
            throw bad("商品库存状态异常，退款未提交，请联系管理员核对");
        audit(actorType,actor,"PRODUCT_REFUND_OFF_SHELF","PRODUCT",productId,"result=SUCCESS;from=LOCKED;to=OFF_SHELF;orderId="+order.get("id"));
    }
    void recordSellerConfirmation(long orderId,long seller,long buyer){
        orderHistory(orderId,"MEMBER",seller,"SELLER_CONFIRM","PAID","PAID",null);
        audit("MEMBER",seller,"ORDER_SELLER_CONFIRM","ORDER",orderId,"卖家已明确确认接单");
        notice(buyer,"ORDER","卖家已确认接单","卖家已确认履约，后续发货请留意订单状态。","ORDER",orderId);
    }
    void recordOrderReview(long orderId,long author,long target,int rating){
        audit("MEMBER",author,"ORDER_REVIEW","ORDER",orderId,"rating="+rating+";target="+target);
        notice(target,"ORDER","收到交易评价","对方已对完成的交易提交评价，可在订单中查看。","ORDER",orderId);
    }
    void auditFlowReview(long actor,long flowId,String status,String reason){audit(actor,"TRANSACTION_FLOW_REVIEW","TRANSACTION_FLOW",flowId,"status="+status+";reason="+reason);}
    void auditTicketPriority(String role,long actor,long ticketId,String detail){audit(role,actor,"TICKET_PRIORITY_UPDATE","TICKET",ticketId,detail);}
    public record FavoriteItem(long id,long product_id,long seller_id,String title,String category,BigDecimal price,Integer condition_level,String description,String status,LocalDateTime favorite_time,String seller_nickname) {}
    public record FavoritePage(List<FavoriteItem> records,long total,int page,int size) {}
    public record FavoriteResponse(int code,String message,FavoritePage data) {}
    @GetMapping("/favorites") @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public FavoriteResponse favorites(@RequestHeader(value="Authorization",required=false) String auth,
            @RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="12") int size) {
        long owner=member(auth);
        if(page<1||size<1||size>50)throw bad("收藏分页参数不合法");
        long total=Objects.requireNonNull(db.queryForObject("SELECT COUNT(*) FROM sh_member_favorite f JOIN sh_product p ON p.id=f.product_id WHERE f.member_id=? AND p.deleted=0",Long.class,owner));
        List<FavoriteItem> records=db.query("SELECT f.id,p.id AS product_id,p.seller_id,p.title,p.category,p.price,p.condition_level,p.description,p.status,f.create_time AS favorite_time,CASE WHEN m.deleted=0 THEN m.nickname ELSE '用户已注销' END AS seller_nickname FROM sh_member_favorite f JOIN sh_product p ON p.id=f.product_id LEFT JOIN sh_member m ON m.id=p.seller_id WHERE f.member_id=? AND p.deleted=0 ORDER BY f.id DESC LIMIT ? OFFSET ?",
            (row,index)->new FavoriteItem(row.getLong("id"),row.getLong("product_id"),row.getLong("seller_id"),row.getString("title"),row.getString("category"),row.getBigDecimal("price"),row.getObject("condition_level",Integer.class),row.getString("description"),row.getString("status"),row.getTimestamp("favorite_time").toLocalDateTime(),row.getString("seller_nickname")),owner,size,(long)(page-1)*size);
        return new FavoriteResponse(0,"ok",new FavoritePage(records,total,page,size));
    }
    @GetMapping("/favorites/ids") @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Map<String,Object> favoriteIds(@RequestHeader(value="Authorization",required=false) String auth) {
        long owner=member(auth);
        return ok(db.queryForList("SELECT f.product_id FROM sh_member_favorite f JOIN sh_product p ON p.id=f.product_id WHERE f.member_id=? AND p.deleted=0 ORDER BY f.id DESC",Long.class,owner));
    }
    @PostMapping("/favorites/{productId}")
    public Map<String,Object> addFavorite(@RequestHeader(value="Authorization",required=false) String auth,@PathVariable long productId) {
        long owner=member(auth);
        Map<String,Object> product=one("SELECT id,seller_id,status FROM sh_product WHERE id=? AND deleted=0",productId);
        if(number(product,"seller_id")==owner)throw bad("不能收藏自己发布的商品");
        if(!"ON_SALE".equals(product.get("status")))throw bad("商品当前不可收藏，可能已下架或售出");
        int inserted=db.update("INSERT IGNORE INTO sh_member_favorite(member_id,product_id) VALUES (?,?)",owner,productId);
        return ok(Map.of("favorited",true,"inserted",inserted>0));
    }
    @DeleteMapping("/favorites/{productId}")
    public Map<String,Object> removeFavorite(@RequestHeader(value="Authorization",required=false) String auth,@PathVariable long productId) {
        long owner=member(auth);
        int removed=db.update("DELETE FROM sh_member_favorite WHERE member_id=? AND product_id=?",owner,productId);
        return ok(Map.of("favorited",false,"removed",removed>0));
    }
    private Map<String,Object> ownedBuyer(String auth,long id){long m=member(auth);return one("SELECT * FROM sh_trade_order WHERE id=? AND buyer_id=? AND deleted=0 FOR UPDATE",id,m);} private void mustStatus(Map<String,Object> o,String s){if(!s.equals(o.get("status")))throw bad("订单当前状态不支持该操作");}
    private long member(String auth){String raw=token(auth);Long id=memberSessions.get(raw);if(id==null)throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"请先登录"); Integer status=db.queryForObject("SELECT status FROM sh_member WHERE id=? AND deleted=0",Integer.class,id);if(status==null||status!=0){memberSessions.remove(raw);throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"账户已停用，请联系平台管理员");}return id;} private long admin(String auth){Long id=adminSessions.get(token(auth));if(id==null)throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"请先登录管理端");return id;} private String token(String auth){return auth==null?"":auth.replaceFirst("(?i)^Bearer\\s+","");}
    private Map<String,Object> one(String sql,Object... values){List<Map<String,Object>> list=db.queryForList(sql,values);if(list.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND,"记录不存在或无权访问");return list.get(0);} private int count(String table){return db.queryForObject("SELECT COUNT(*) FROM "+table+" WHERE deleted=0",Integer.class);} private int countWhere(String table,String where){return db.queryForObject("SELECT COUNT(*) FROM "+table+" WHERE deleted=0 AND "+where,Integer.class);}
    private static Map<String,Object> ok(Object data){return Map.of("code",0,"message","ok","data",data);}
    private static ResponseStatusException bad(String text){return new ResponseStatusException(HttpStatus.BAD_REQUEST,text);}
    static String checkedPassword(String value){
        if(value.getBytes(java.nio.charset.StandardCharsets.UTF_8).length>72)throw bad("密码 UTF-8 编码不能超过 72 字节，请减少中文或表情符号数量");
        return value;
    }
    private static String required(Map<String,Object>b,String k,int max){
        String s=text(b,k,max,"");if(s.isBlank())throw bad(k+"不能为空");
        return Set.of("password","currentPassword","newPassword").contains(k)?checkedPassword(s):s;
    }
    static String productReviewNote(String action,Map<String,Object> body){
        return "OFF_SHELF".equals(action) ? required(body,"reviewNote",500) : text(body,"reviewNote",500,"");
    }
    private static String text(Map<String,Object>b,String k,int max,String fallback){if(b==null||b.get(k)==null)return fallback;String s=String.valueOf(b.get(k)).trim();if(s.length()>max)throw bad(k+"长度超限");return s;}
    private static long longValue(Map<String,Object>b,String k){try{return Long.parseLong(String.valueOf(b.get(k)));}catch(Exception e){throw bad(k+"无效");}}
    private static int integer(Map<String,Object>b,String k,int fallback){try{return b==null||b.get(k)==null?fallback:Integer.parseInt(String.valueOf(b.get(k)));}catch(Exception e){throw bad(k+"无效");}}
    private static BigDecimal decimal(Map<String,Object>b,String k){try{return new BigDecimal(String.valueOf(b.get(k)));}catch(Exception e){throw bad(k+"无效");}}
    private static long number(Map<String,Object>b,String k){return ((Number)b.get(k)).longValue();}
}
