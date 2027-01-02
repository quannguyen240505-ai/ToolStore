package vn.edu.qnu.toolstore.order.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.salespointframework.useraccount.UserAccount.UserAccountIdentifier;

class OrderLookupRateLimiterTest {
    @Test
    void rollingWindowAndIndependentAccounts() {
        var clock = new MutableClock();
        var limiter = new OrderLookupRateLimiter(clock);
        var a = UserAccountIdentifier.of("a");
        var b = UserAccountIdentifier.of("b");
        for (int i = 0; i < 10; i++) {
            assertTrue(limiter.tryAcquire(a));
        }
        assertFalse(limiter.tryAcquire(a));
        assertTrue(limiter.tryAcquire(b));
        clock.now = clock.now.plusSeconds(59).plusMillis(999);
        assertFalse(limiter.tryAcquire(a));
        clock.now = clock.now.plusMillis(1);
        assertTrue(limiter.tryAcquire(a));
        for (int i = 0; i < 9; i++) {
            assertTrue(limiter.tryAcquire(a));
        }
        assertFalse(limiter.tryAcquire(a));
    }

    @Test
    void concurrentRequestsNeverExceedTen() {
        var limiter = new OrderLookupRateLimiter(Clock.fixed(Instant.EPOCH, ZoneOffset.UTC));
        var id = UserAccountIdentifier.of("concurrent");
        var accepted = new AtomicInteger();
        try (var pool = Executors.newFixedThreadPool(8)) {
            for (int i = 0; i < 40; i++) {
                pool.submit(() -> {
                    if (limiter.tryAcquire(id)) {
                        accepted.incrementAndGet();
                    }
                });
            }
        }
        assertEquals(10, accepted.get());
    }

    private static final class MutableClock extends Clock {
        private Instant now = Instant.EPOCH;
        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return Clock.fixed(now, zone);
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
