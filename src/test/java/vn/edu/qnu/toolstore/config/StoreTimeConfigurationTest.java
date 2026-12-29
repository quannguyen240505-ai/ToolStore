package vn.edu.qnu.toolstore.config;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;

class StoreTimeConfigurationTest {

    @Test
    void clockUsesShopTimezone() {
        assertEquals(StoreTimeConfiguration.STORE_ZONE,
                new StoreTimeConfiguration().toolStoreClock().getZone());
    }

    @Test
    void midnightInVietnamIsPreviousDayAt17Utc() {
        var actual = LocalDateTime.ofInstant(
                Instant.parse("2026-12-28T17:00:00Z"), StoreTimeConfiguration.STORE_ZONE);
        assertEquals(LocalDate.of(2026, 12, 29), actual.toLocalDate());
        assertEquals(0, actual.getHour());
    }
}
