package vn.edu.qnu.toolstore.order.service;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import org.salespointframework.useraccount.UserAccount.UserAccountIdentifier;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

/** Cửa sổ trượt 60 giây theo ID tài khoản; kiểm tra và ghi lượt là nguyên tử. */
@Component
public class OrderLookupRateLimiter {
    private static final int MAX_REQUESTS = 10;
    private static final int WINDOW_SECONDS = 60;
    private final Map<UserAccountIdentifier, Deque<Instant>> attempts = new HashMap<>();
    private final Clock clock;

    public OrderLookupRateLimiter(@Qualifier("toolStoreClock") Clock clock) {
        this.clock = Objects.requireNonNull(clock);
    }

    /** Kiểm tra và ghi nhận lượt tra cứu trong cùng vùng đồng bộ. */
    public synchronized boolean tryAcquire(UserAccountIdentifier id) {
        Objects.requireNonNull(id);
        var now = clock.instant();
        var cutoff = now.minusSeconds(WINDOW_SECONDS);
        attempts.values().forEach(times -> {
            while (!times.isEmpty() && !times.peekFirst().isAfter(cutoff)) {
                times.removeFirst();
            }
        });
        attempts.values().removeIf(Deque::isEmpty);
        var times = attempts.computeIfAbsent(id, ignored -> new ArrayDeque<>());
        if (times.size() >= MAX_REQUESTS) {
            return false;
        }
        times.addLast(now);
        return true;
    }
}
