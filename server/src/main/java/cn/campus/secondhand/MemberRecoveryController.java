package cn.campus.secondhand;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCrypt;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/auth")
@ConditionalOnExpression("'${spring.flyway.target:3}' == '4' || '${spring.flyway.target:3}' == '5'")
public class MemberRecoveryController {
    private final JdbcTemplate db;
    private final ApiController api;
    private final TransactionTemplate transaction;
    private final RecoveryRateLimiter limiter = new RecoveryRateLimiter();
    public record Result(int code, String message, Object data) {}
    public record Status(boolean configured, long generation, LocalDateTime expiresAt,
                         boolean used, boolean expired) {}
    public record Issued(String recoveryCode, long generation, LocalDateTime expiresAt) {}

    public MemberRecoveryController(JdbcTemplate db, ApiController api, PlatformTransactionManager manager) {
        this.db = db; this.api = api; this.transaction = new TransactionTemplate(manager);
    }

    @GetMapping("/recovery-code")
    public ResponseEntity<Result> status(@RequestHeader(value="Authorization", required=false) String auth) {
        long member = api.authenticatedMember(auth);
        var rows = db.queryForList("SELECT generation,expires_at,used_at FROM sh_member_recovery WHERE member_id=?", member);
        if (rows.isEmpty()) return ok(new Status(false, 0, null, false, false));
        var row = rows.get(0);
        LocalDateTime expiry = time(row, "expires_at");
        return ok(new Status(true, number(row, "generation"), expiry,
            row.get("used_at") != null, !expiry.isAfter(now())));
    }

    @PostMapping("/recovery-code")
    public ResponseEntity<Result> issue(@RequestHeader(value="Authorization", required=false) String auth,
                                       @RequestBody Map<String,Object> body, HttpServletRequest request) {
        long member = api.authenticatedMember(auth);
        limiter.acquire(request.getRemoteAddr());
        String current = password(body, "currentPassword", false);
        Issued result = transaction.execute(tx -> {
            verifyCurrentPassword(member, current);
            String code = RecoveryCode.generate();
            LocalDateTime expiry = now().plusDays(180);
            db.update("INSERT INTO sh_member_recovery(member_id,verifier,expires_at) VALUES (?,?,?) " +
                "ON DUPLICATE KEY UPDATE verifier=VALUES(verifier),generation=generation+1," +
                "expires_at=VALUES(expires_at),used_at=NULL,failed_attempts=0,locked_until=NULL,created_at=CURRENT_TIMESTAMP",
                member, RecoveryCode.verifier(code), Timestamp.valueOf(expiry));
            long generation = db.queryForObject("SELECT generation FROM sh_member_recovery WHERE member_id=?", Long.class, member);
            audit(member, "MEMBER_RECOVERY_ISSUE", "generation=" + generation);
            return new Issued(code, generation, expiry);
        });
        return ok(result);
    }

    @DeleteMapping("/recovery-code")
    public ResponseEntity<Result> revoke(@RequestHeader(value="Authorization", required=false) String auth,
                                        @RequestBody Map<String,Object> body, HttpServletRequest request) {
        long member = api.authenticatedMember(auth);
        limiter.acquire(request.getRemoteAddr());
        String current = password(body, "currentPassword", false);
        transaction.executeWithoutResult(tx -> {
            verifyCurrentPassword(member, current);
            db.update("UPDATE sh_member_recovery SET used_at=CURRENT_TIMESTAMP WHERE member_id=? AND used_at IS NULL", member);
            audit(member, "MEMBER_RECOVERY_REVOKE", "result=SUCCESS");
        });
        return ok(true);
    }

    @PostMapping("/recover-password")
    public ResponseEntity<Result> reset(@RequestBody Map<String,Object> body, HttpServletRequest request) {
        limiter.acquire(request.getRemoteAddr());
        String username = text(body, "username", 32), code = text(body, "recoveryCode", 43);
        String next = password(body, "newPassword", true);
        if (username.isBlank() || !RecoveryCode.valid(code)) throw invalid();
        Boolean success = transaction.execute(tx -> {
            List<Map<String,Object>> members = db.queryForList(
                "SELECT id,status FROM sh_member WHERE username=? AND deleted=0 FOR UPDATE", username);
            if (members.isEmpty() || number(members.get(0), "status") != 0) return false;
            long member = number(members.get(0), "id");
            var rows = db.queryForList("SELECT verifier,expires_at,used_at,failed_attempts,locked_until " +
                "FROM sh_member_recovery WHERE member_id=? FOR UPDATE", member);
            if (rows.isEmpty()) return false;
            var row = rows.get(0);
            LocalDateTime now = now(), expiry = time(row, "expires_at"), locked = time(row, "locked_until");
            if (row.get("used_at") != null || !expiry.isAfter(now) || (locked != null && locked.isAfter(now))) return false;
            if (!RecoveryCode.matches(code, String.valueOf(row.get("verifier")))) {
                long attempts = locked != null ? 1 : number(row, "failed_attempts") + 1;
                db.update("UPDATE sh_member_recovery SET failed_attempts=?,locked_until=? WHERE member_id=?",
                    attempts, attempts >= 5 ? Timestamp.valueOf(now.plusMinutes(15)) : null, member);
                audit(member, "MEMBER_RECOVERY_REJECT", "result=INVALID_CODE");
                return false;
            }
            db.update("UPDATE sh_member SET password=? WHERE id=?", BCrypt.hashpw(next, BCrypt.gensalt()), member);
            db.update("UPDATE sh_member_recovery SET used_at=?,failed_attempts=0,locked_until=NULL WHERE member_id=?",
                Timestamp.valueOf(now), member);
            audit(member, "MEMBER_PASSWORD_RECOVER", "result=SUCCESS");
            api.revokeMemberSessionsAfterCommit(member);
            return true;
        });
        if (!Boolean.TRUE.equals(success)) throw invalid();
        return ok(true);
    }

    private void verifyCurrentPassword(long member, String current) {
        var rows = db.queryForList("SELECT password,status FROM sh_member WHERE id=? AND deleted=0 FOR UPDATE", member);
        if (rows.isEmpty() || number(rows.get(0), "status") != 0 ||
            !BCrypt.checkpw(current, String.valueOf(rows.get(0).get("password")))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "当前密码不正确或账户不可用");
        }
    }
    private void audit(long member, String action, String detail) {
        db.update("INSERT INTO sh_audit_log(actor_type,actor_id,action,biz_type,biz_id,detail) " +
            "VALUES ('MEMBER',?,?,'MEMBER',?,?)", member, action, member, detail);
    }
    private LocalDateTime now() {
        return db.queryForObject("SELECT CURRENT_TIMESTAMP", Timestamp.class).toLocalDateTime();
    }
    static String password(Map<String,Object> body, String field, boolean minimum) {
        String value = text(body, field, 64);
        if (value.isBlank() || (minimum && value.length() < 6))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "密码不能为空，新密码至少6位");
        return ApiController.checkedPassword(value);
    }
    private static String text(Map<String,Object> body, String field, int max) {
        Object raw = body == null ? null : body.get(field);
        if (!(raw instanceof String)) throw invalid();
        String value = ((String) raw).trim();
        if (value.length() > max) throw invalid();
        return value;
    }
    private static long number(Map<String,Object> row, String field) { return ((Number)row.get(field)).longValue(); }
    private static LocalDateTime time(Map<String,Object> row, String field) {
        Object value = row.get(field);
        return value == null ? null : value instanceof Timestamp stamp ? stamp.toLocalDateTime() : (LocalDateTime)value;
    }
    private static ResponseStatusException invalid() {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, "恢复信息无效或暂不可用，请核对或稍后重试");
    }
    private static ResponseEntity<Result> ok(Object data) {
        return ResponseEntity.ok().header("Cache-Control", "no-store").body(new Result(0, "ok", data));
    }
}
