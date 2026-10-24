package cn.campus.secondhand;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import java.util.HashMap;
import java.util.Map;
import java.util.function.LongSupplier;

final class RecoveryRateLimiter {
    private static final long WINDOW = 60_000_000_000L;
    private final Map<String, Window> clients = new HashMap<>();
    private final LongSupplier clock;
    private Window global;
    private record Window(long started, int count) {}

    RecoveryRateLimiter() { this(System::nanoTime); }
    RecoveryRateLimiter(LongSupplier clock) { this.clock = clock; }

    synchronized void acquire(String remoteAddress) {
        long now = clock.getAsLong();
        clients.entrySet().removeIf(entry -> now - entry.getValue().started() >= WINDOW);
        if (global == null || now - global.started() >= WINDOW) global = new Window(now, 0);
        Window client = clients.get(remoteAddress);
        if (client == null) client = new Window(now, 0);
        if (global.count() >= 120 || client.count() >= 30 ||
            (!clients.containsKey(remoteAddress) && clients.size() >= 4096)) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "操作过于频繁，请一分钟后重试");
        }
        global = new Window(global.started(), global.count() + 1);
        clients.put(remoteAddress, new Window(client.started(), client.count() + 1));
    }
}
