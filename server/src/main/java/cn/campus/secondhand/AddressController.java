package cn.campus.secondhand;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.util.*;

@RestController
@RequestMapping("/api/addresses")
@CrossOrigin
public class AddressController {
    private final JdbcTemplate db;
    private final ApiController api;
    public AddressController(JdbcTemplate db,ApiController api) {
        this.db=db; this.api=api;
    }
    @GetMapping
    public Map<String,Object> list(@RequestHeader(value="Authorization",required=false) String auth) {
        return ok(db.queryForList("SELECT id,recipient_name,phone,detail,is_default FROM sh_member_address WHERE member_id=? AND deleted=0 ORDER BY is_default DESC,id DESC",api.authenticatedMember(auth)));
    }
    @PostMapping @Transactional(isolation=Isolation.READ_COMMITTED)
    public Map<String,Object> create(@RequestHeader(value="Authorization",required=false) String auth,@RequestBody Map<String,Object> body,HttpServletRequest request) {
        long member=lockMember(auth); Fields fields=fields(body);
        int count=db.queryForList("SELECT id FROM sh_member_address WHERE member_id=? AND deleted=0 FOR UPDATE",member).size();
        if(count>=20) throw bad("最多保存 20 个收货地址");
        boolean first=count==0||fields.defaultAddress;
        if(first) db.update("UPDATE sh_member_address SET is_default=0 WHERE member_id=? AND deleted=0",member);
        var key=new org.springframework.jdbc.support.GeneratedKeyHolder();
        db.update(connection -> {var statement=connection.prepareStatement("INSERT INTO sh_member_address(member_id,recipient_name,phone,detail,is_default) VALUES (?,?,?,?,?)",java.sql.Statement.RETURN_GENERATED_KEYS);statement.setLong(1,member);statement.setString(2,fields.name);statement.setString(3,fields.phone);statement.setString(4,fields.detail);statement.setBoolean(5,first);return statement;},key);
        long id=Objects.requireNonNull(key.getKey()).longValue(); audit(member,id,"CREATE",request); return ok(owned(id,member));
    }
    @PutMapping("/{id}") @Transactional(isolation=Isolation.READ_COMMITTED)
    public Map<String,Object> update(@RequestHeader(value="Authorization",required=false) String auth,@PathVariable long id,@RequestBody Map<String,Object> body,HttpServletRequest request) {
        long member=lockMember(auth); owned(id,member); Fields fields=fields(body);
        if(fields.defaultAddress) db.update("UPDATE sh_member_address SET is_default=0 WHERE member_id=? AND deleted=0",member);
        db.update("UPDATE sh_member_address SET recipient_name=?,phone=?,detail=?,is_default=? WHERE id=? AND member_id=? AND deleted=0",fields.name,fields.phone,fields.detail,fields.defaultAddress,id,member);
        ensureDefault(member); audit(member,id,"UPDATE",request); return ok(owned(id,member));
    }
    @DeleteMapping("/{id}") @Transactional(isolation=Isolation.READ_COMMITTED)
    public Map<String,Object> delete(@RequestHeader(value="Authorization",required=false) String auth,@PathVariable long id,HttpServletRequest request) {
        long member=lockMember(auth); owned(id,member);
        db.update("UPDATE sh_member_address SET deleted=1,is_default=0 WHERE id=? AND member_id=?",id,member);
        ensureDefault(member); audit(member,id,"DELETE",request); return ok(true);
    }
    @PostMapping("/{id}/default") @Transactional(isolation=Isolation.READ_COMMITTED)
    public Map<String,Object> makeDefault(@RequestHeader(value="Authorization",required=false) String auth,@PathVariable long id,HttpServletRequest request) {
        long member=lockMember(auth); owned(id,member);
        db.update("UPDATE sh_member_address SET is_default=0 WHERE member_id=? AND deleted=0",member);
        db.update("UPDATE sh_member_address SET is_default=1 WHERE id=? AND member_id=?",id,member);
        audit(member,id,"DEFAULT",request); return ok(true);
    }
    private long lockMember(String auth) {
        long member=api.authenticatedMember(auth);
        if(db.queryForList("SELECT id FROM sh_member WHERE id=? AND status=0 AND deleted=0 FOR UPDATE",member).isEmpty()) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"账户已停用");
        return member;
    }
    private Map<String,Object> owned(long id,long member) {
        var rows=db.queryForList("SELECT id,recipient_name,phone,detail,is_default FROM sh_member_address WHERE id=? AND member_id=? AND deleted=0 FOR UPDATE",id,member);
        if(rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND,"地址不存在或无权访问"); return rows.get(0);
    }
    private void ensureDefault(long member) {
        if(!db.queryForList("SELECT id FROM sh_member_address WHERE member_id=? AND deleted=0 AND is_default=1 FOR UPDATE",member).isEmpty()) return;
        var rows=db.queryForList("SELECT id FROM sh_member_address WHERE member_id=? AND deleted=0 ORDER BY id LIMIT 1 FOR UPDATE",member);
        if(!rows.isEmpty()) db.update("UPDATE sh_member_address SET is_default=1 WHERE id=?",rows.get(0).get("id"));
    }
    private void audit(long member,long id,String action,HttpServletRequest request) {db.update("INSERT INTO sh_audit_log(actor_type,actor_id,action,biz_type,biz_id,detail) VALUES ('MEMBER',?,?,'ADDRESS',?,?)",member,"ADDRESS_"+action,id,"ip="+request.getRemoteAddr());}
    private record Fields(String name,String phone,String detail,boolean defaultAddress) { }
    private static Fields fields(Map<String,Object> body) {
        String name=required(body,"recipientName",64), phone=required(body,"phone",20), detail=required(body,"detail",500);
        if(!phone.matches("[+0-9][0-9 -]{5,19}")) throw bad("联系电话格式无效");
        if(body.get("isDefault")!=null&&!(body.get("isDefault") instanceof Boolean)) throw bad("默认地址标记无效");
        return new Fields(name,phone,detail,Boolean.TRUE.equals(body.get("isDefault")));
    }
    private static String required(Map<String,Object> body,String key,int max) {String value=Objects.toString(body.get(key),"").trim();if(value.isBlank()||value.length()>max)throw bad(key+"为空或长度超限");return value;}
    private static ResponseStatusException bad(String text) {return new ResponseStatusException(HttpStatus.BAD_REQUEST,text);}
    private static Map<String,Object> ok(Object data) {return Map.of("code",0,"message","ok","data",data);}
}
