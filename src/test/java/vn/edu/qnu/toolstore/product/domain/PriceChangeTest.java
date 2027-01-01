package vn.edu.qnu.toolstore.product.domain;

import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.salespointframework.catalog.Product.ProductIdentifier;
import org.salespointframework.useraccount.UserAccount.UserAccountIdentifier;

import static org.junit.jupiter.api.Assertions.*;

class PriceChangeTest {

    private static final ProductIdentifier PID = ProductIdentifier.of("prd-001");
    private static final UserAccountIdentifier UID = UserAccountIdentifier.of("acc-001");
    private static final Instant UPDATED_AT = Instant.parse("2026-12-29T07:00:00Z");
    private static final Instant EFFECTIVE_AT = Instant.parse("2026-12-29T17:00:00Z");

    @Test
    void constructsImmutablePriceChangeAndTrimsUpdaterName() {
        var change = new PriceChange(PID, 1L, 135_000L, UID, "  Phan Văn Sáng  ", UPDATED_AT, EFFECTIVE_AT);

        assertNotNull(change.getId());
        assertEquals(PID, change.getProductId());
        assertEquals(1L, change.getRevision());
        assertEquals(135_000L, change.getPriceVnd());
        assertEquals(UID, change.getUpdatedBy());
        assertEquals("Phan Văn Sáng", change.getUpdatedByName());
        assertEquals(UPDATED_AT, change.getUpdatedAt());
        assertEquals(EFFECTIVE_AT, change.getEffectiveAt());

        var blankNameFallback = new PriceChange(PID, 2L, 140_000L, UID, "   ", UPDATED_AT, EFFECTIVE_AT);
        assertEquals(UID.toString(), blankNameFallback.getUpdatedByName());
    }

    @Test
    void rejectsNonPositiveRevisionOrPriceAndMissingRequiredFields() {
        assertThrows(IllegalArgumentException.class,
                () -> new PriceChange(PID, 0L, 100_000L, UID, "Manager", UPDATED_AT, EFFECTIVE_AT));
        assertThrows(IllegalArgumentException.class,
                () -> new PriceChange(PID, -1L, 100_000L, UID, "Manager", UPDATED_AT, EFFECTIVE_AT));
        assertThrows(IllegalArgumentException.class,
                () -> new PriceChange(PID, 1L, 0L, UID, "Manager", UPDATED_AT, EFFECTIVE_AT));
        assertThrows(IllegalArgumentException.class,
                () -> new PriceChange(PID, 1L, -500L, UID, "Manager", UPDATED_AT, EFFECTIVE_AT));
        assertThrows(NullPointerException.class,
                () -> new PriceChange(null, 1L, 100_000L, UID, "Manager", UPDATED_AT, EFFECTIVE_AT));
        assertThrows(NullPointerException.class,
                () -> new PriceChange(PID, 1L, 100_000L, null, "Manager", UPDATED_AT, EFFECTIVE_AT));
        assertThrows(NullPointerException.class,
                () -> new PriceChange(PID, 1L, 100_000L, UID, "Manager", null, EFFECTIVE_AT));
        assertThrows(NullPointerException.class,
                () -> new PriceChange(PID, 1L, 100_000L, UID, "Manager", UPDATED_AT, null));
    }
}
