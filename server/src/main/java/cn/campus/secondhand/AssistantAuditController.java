package cn.campus.secondhand;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.util.*;

@RestController
@RequestMapping("/api/admin/assistant-invocations")
@CrossOrigin
public class AssistantAuditController {
    private final JdbcTemplate db;
    private final ApiController api;

    public AssistantAuditController(JdbcTemplate db, ApiController api) {
        this.db = db;
        this.api = api;
    }

    @GetMapping
    public Map<String, Object> list(
            @RequestHeader(value = "Authorization", required = false) String auth,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "50") int size,
            @RequestParam(required = false) String traceId,
            @RequestParam(required = false) Long memberId,
            @RequestParam(required = false) String tool,
            @RequestParam(required = false) String result) {
        String role = String.valueOf(api.staffAccount(auth).get("role"));
        if (!Set.of("SUPER_ADMIN", "ADMIN").contains(role)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "仅管理员可查询助手调用审计");
        }
        if (page < 1 || page > 1000000 || size < 1 || size > 100 || memberId != null && memberId < 1) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "分页或会员编号无效");
        }
        StringBuilder where = new StringBuilder(" WHERE 1=1");
        List<Object> args = new ArrayList<>();
        filter(where, args, "trace_id", traceId, 36);
        filter(where, args, "tool", tool, 64);
        filter(where, args, "result", result, 24);
        if (memberId != null) { where.append(" AND member_id=?"); args.add(memberId); }
        Long total = db.queryForObject("SELECT COUNT(*) FROM sh_assistant_invocation" + where, Long.class, args.toArray());
        args.add(size);
        args.add((long) (page - 1) * size);
        var records = db.queryForList("SELECT id,trace_id,member_id,tool,result,argument_summary,remote_ip,create_time FROM sh_assistant_invocation"
                + where + " ORDER BY id DESC LIMIT ? OFFSET ?", args.toArray());
        return Map.of("code", 0, "message", "ok", "data", Map.of("records", records, "total", total, "page", page, "size", size));
    }

    private static void filter(StringBuilder where, List<Object> args, String column, String value, int max) {
        if (value == null || value.isBlank()) return;
        value = value.trim();
        if (value.length() > max) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "审计筛选条件过长");
        where.append(" AND ").append(column).append("=?");
        args.add(value);
    }
}
