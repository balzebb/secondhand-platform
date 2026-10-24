package cn.campus.secondhand;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import java.util.Map;

@RestController
public class RecoveryAvailabilityController {
    private final boolean enabled;
    public RecoveryAvailabilityController(@Value("${spring.flyway.target:3}") String target) {
        this.enabled = "4".equals(target) || "5".equals(target);
    }
    @GetMapping("/api/auth/recovery-availability")
    public ResponseEntity<?> availability() {
        return ResponseEntity.ok().header("Cache-Control", "no-store")
            .body(Map.of("code", 0, "message", "ok", "data", Map.of("enabled", enabled)));
    }
}
