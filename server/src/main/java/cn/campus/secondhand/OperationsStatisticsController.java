package cn.campus.secondhand;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.math.BigDecimal;
import java.util.*;

@RestController
@RequestMapping("/api/admin/statistics")
@CrossOrigin
public class OperationsStatisticsController {
    private final JdbcTemplate db;
    private final ApiController api;
    public OperationsStatisticsController(JdbcTemplate db, ApiController api) { this.db = db; this.api = api; }

    @GetMapping
    @Transactional(readOnly=true, isolation=Isolation.REPEATABLE_READ)
    public Map<String, Object> statistics(@RequestHeader(value="Authorization", required=false) String auth) {
        if (!Set.of("SUPER_ADMIN", "ADMIN").contains(String.valueOf(api.staffAccount(auth).get("role")))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "仅管理员可查看全局运营统计");
        }
        var products = states("sh_product", "ON_SALE", "LOCKED", "OFF_SHELF", "SOLD");
        var orders = states("sh_trade_order", "PENDING_PAYMENT", "PAID", "SHIPPED", "COMPLETED", "CANCELED", "REFUNDING", "DISPUTED", "REFUNDED");
        var refunds = states("sh_refund_request", "PENDING_SELLER", "UNDER_SERVICE_REVIEW", "PENDING_ADMIN_DECISION", "APPROVED", "REJECTED");
        var tickets = states("sh_support_ticket", "WAITING", "PROCESSING", "ESCALATED", "RESOLVED", "CLOSED");
        BigDecimal paid = amount("SELECT COALESCE(SUM(amount),0) FROM sh_transaction_flow WHERE type='PAY' AND status='SUCCESS'");
        BigDecimal refunded = amount("SELECT COALESCE(SUM(amount),0) FROM sh_transaction_flow WHERE type='REFUND' AND status='SUCCESS'");
        BigDecimal completed = amount("SELECT COALESCE(SUM(amount),0) FROM sh_trade_order WHERE deleted=0 AND status='COMPLETED'");
        var totals = Map.of("members", db.queryForObject("SELECT COUNT(*) FROM sh_member WHERE deleted=0", Long.class),
                "products", count(products), "orders", count(orders), "refunds", count(refunds), "tickets", count(tickets));
        long paidOrders=db.queryForObject("SELECT COUNT(DISTINCT order_id) FROM sh_transaction_flow WHERE type='PAY' AND status='SUCCESS'",Long.class);
        long refundedOrders=db.queryForObject("SELECT COUNT(DISTINCT f.order_id) FROM sh_transaction_flow f WHERE f.type='REFUND' AND f.status='SUCCESS' AND EXISTS(SELECT 1 FROM sh_transaction_flow p WHERE p.order_id=f.order_id AND p.type='PAY' AND p.status='SUCCESS')",Long.class);
        var handling=db.queryForMap("""
                SELECT COUNT(*) handled_tickets,COALESCE(SUM(TIMESTAMPDIFF(SECOND,h.started_at,h.finished_at)),0) total_seconds
                FROM sh_support_ticket t
                JOIN (
                    SELECT ticket_id,
                           MIN(CASE WHEN action='START_PROCESSING' THEN create_time END) started_at,
                           MIN(CASE WHEN action IN ('RESOLVE','CLOSE') THEN create_time END) finished_at
                    FROM sh_ticket_history GROUP BY ticket_id
                ) h ON h.ticket_id=t.id
                WHERE t.deleted=0 AND t.status IN ('RESOLVED','CLOSED')
                  AND h.started_at IS NOT NULL AND h.finished_at>=h.started_at
                """);
        var metrics=OperationsMetrics.summarize(paidOrders,refundedOrders,((Number)handling.get("handled_tickets")).longValue(),new BigDecimal(handling.get("total_seconds").toString()));
        return Map.of("code", 0, "message", "ok", "data", Map.of("totals", totals,
                "productStates", products, "orderStates", orders, "refundStates", refunds, "ticketStates", tickets,
                "metrics",metrics,
                "amounts", Map.of("paid", paid, "refunded", refunded, "paidLessRefunded", paid.subtract(refunded), "completed", completed)));
    }

    private Map<String, Long> states(String table, String... names) {
        Map<String, Long> result = new LinkedHashMap<>();
        for (String name : names) result.put(name, 0L);
        for (var row : db.queryForList("SELECT status,COUNT(*) total FROM " + table + " WHERE deleted=0 GROUP BY status")) {
            result.put(String.valueOf(row.get("status")), ((Number)row.get("total")).longValue());
        }
        return result;
    }
    private static long count(Map<String, Long> states) { return states.values().stream().mapToLong(Long::longValue).sum(); }
    private BigDecimal amount(String sql) { return db.queryForObject(sql, BigDecimal.class); }
}
