package vn.edu.qnu.toolstore.product.service;

import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.salespointframework.catalog.Product.ProductIdentifier;
import org.salespointframework.useraccount.UserAccount.UserAccountIdentifier;
import vn.edu.qnu.toolstore.config.StoreTimeConfiguration;
import vn.edu.qnu.toolstore.product.ProductNotFoundException;
import vn.edu.qnu.toolstore.product.ProductStatus;
import vn.edu.qnu.toolstore.product.domain.PriceChange;
import vn.edu.qnu.toolstore.product.domain.ToolProduct;
import vn.edu.qnu.toolstore.product.repository.PriceChangeRepository;
import vn.edu.qnu.toolstore.product.repository.ToolProductCatalog;

import static org.junit.jupiter.api.Assertions.*;

class PriceServiceTest {

    @Test
    void computesNextLocalMidnightInStoreTimezoneAcrossDayAndYearBoundaries() {
        var zone = StoreTimeConfiguration.STORE_ZONE; // Asia/Ho_Chi_Minh (UTC+7)

        // 2026-12-29 14:20:00+07:00 -> 2026-12-30 00:00:00+07:00 = 2026-12-29T17:00:00Z
        assertEquals(Instant.parse("2026-12-29T17:00:00Z"),
                PriceService.nextLocalMidnight(Instant.parse("2026-12-29T07:20:00Z"), zone));

        // 2026-12-29 23:59:59.999+07:00 -> still 2026-12-30 00:00:00+07:00
        assertEquals(Instant.parse("2026-12-29T17:00:00Z"),
                PriceService.nextLocalMidnight(Instant.parse("2026-12-29T16:59:59.999Z"), zone));

        // Exact 2026-12-30 00:00:00+07:00 -> next day 2026-12-31 00:00:00+07:00
        assertEquals(Instant.parse("2026-12-30T17:00:00Z"),
                PriceService.nextLocalMidnight(Instant.parse("2026-12-29T17:00:00Z"), zone));

        // Year boundary: 2026-12-31 21:30+07:00 -> 2027-01-01 00:00+07:00 = 2026-12-31T17:00:00Z
        assertEquals(Instant.parse("2026-12-31T17:00:00Z"),
                PriceService.nextLocalMidnight(Instant.parse("2026-12-31T14:30:00Z"), zone));
    }

    @Test
    void validatesPositiveIntegerVndAndRejectsZeroNegativeFractionalAndOverflow() {
        assertEquals(135_000L, PriceService.validatePositiveVnd(new BigDecimal("135000")));
        assertEquals(135_000L, PriceService.validatePositiveVnd(new BigDecimal("135000.00")));
        assertEquals(Long.MAX_VALUE, PriceService.validatePositiveVnd(BigDecimal.valueOf(Long.MAX_VALUE)));

        assertTrue(assertThrows(ProductValidationException.class,
                () -> PriceService.validatePositiveVnd(null)).errors().containsKey("price"));
        assertTrue(assertThrows(ProductValidationException.class,
                () -> PriceService.validatePositiveVnd(BigDecimal.ZERO)).errors().containsKey("price"));
        assertTrue(assertThrows(ProductValidationException.class,
                () -> PriceService.validatePositiveVnd(new BigDecimal("-1000"))).errors().containsKey("price"));
        assertTrue(assertThrows(ProductValidationException.class,
                () -> PriceService.validatePositiveVnd(new BigDecimal("135000.5"))).errors().containsKey("price"));
        assertTrue(assertThrows(ProductValidationException.class,
                () -> PriceService.validatePositiveVnd(BigDecimal.valueOf(Long.MAX_VALUE).add(BigDecimal.ONE)))
                .errors().containsKey("price"));
        assertTrue(assertThrows(ProductValidationException.class,
                () -> PriceService.validatePositiveVnd(new BigDecimal("1e1000000"))).errors().containsKey("price"));
    }

    @Test
    void resolvesInitialPriceBeforeMidnightAndLatestRevisionAtAndAfterMidnightWithoutMutatingProductPrice() {
        var product = new ToolProduct("BUA-PRICE", "Búa kiểm giá", 100_000L, "Búa", "Cái",
                "Đóng đinh", "hammer.png", null, null, null, Map.of(), ProductStatus.ACTIVE);
        var pid = product.getId();
        var uid = UserAccountIdentifier.of("mgr-1");

        var products = Map.of(pid, product);
        var changes = new ArrayList<PriceChange>();

        var day2Midnight = Instant.parse("2026-12-29T17:00:00Z"); // 2026-12-30 00:00+07:00
        var day3Midnight = Instant.parse("2026-12-30T17:00:00Z"); // 2026-12-31 00:00+07:00
        changes.add(new PriceChange(pid, 1L, 120_000L, uid, "Quản lý A",
                Instant.parse("2026-12-29T06:00:00Z"), day2Midnight));
        changes.add(new PriceChange(pid, 2L, 125_000L, uid, "Quản lý B",
                Instant.parse("2026-12-29T08:00:00Z"), day2Midnight));
        changes.add(new PriceChange(pid, 3L, 140_000L, uid, "Quản lý A",
                Instant.parse("2026-12-30T03:00:00Z"), day3Midnight));

        var service = new PriceService(inMemoryCatalog(products), inMemoryHistory(changes), null,
                Clock.fixed(day2Midnight.minusSeconds(1), StoreTimeConfiguration.STORE_ZONE));

        // 1ms before 00:00 -> still initial price
        assertEquals(100_000L, service.resolveAt(pid, day2Midnight.minusMillis(1)));
        assertEquals(100_000L, service.currentPriceVnd(pid));

        // Exact 00:00 day 2 -> revision 2 wins (last valid update on day 1)
        assertEquals(125_000L, service.resolveAt(pid, day2Midnight));
        assertEquals(125_000L, service.resolveAt(pid, day3Midnight.minusMillis(1)));

        // Exact 00:00 day 3 -> revision 3 wins
        assertEquals(140_000L, service.resolveAt(pid, day3Midnight));

        // Historical resolution at day 2 still returns revision 2; Product.getPrice() never mutated
        assertEquals(125_000L, service.resolveAt(pid, day2Midnight.plusSeconds(3600)));
        assertEquals(100_000L, product.initialPriceVnd());

        // Missing product or null arguments rejected
        assertThrows(ProductNotFoundException.class, () -> service.resolveAt(ProductIdentifier.of("missing"), day2Midnight));
        assertThrows(IllegalArgumentException.class, () -> service.resolveAt(null, day2Midnight));
        assertThrows(NullPointerException.class, () -> service.resolveAt(pid, null));
    }

    private static ToolProductCatalog inMemoryCatalog(Map<ProductIdentifier, ToolProduct> store) {
        var data = new LinkedHashMap<>(store);
        return (ToolProductCatalog) Proxy.newProxyInstance(
                ToolProductCatalog.class.getClassLoader(),
                new Class<?>[]{ToolProductCatalog.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "findById", "lockById" -> Optional.ofNullable(data.get(args[0]));
                    case "save" -> {
                        var p = (ToolProduct) args[0];
                        data.put(p.getId(), p);
                        yield p;
                    }
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }

    private static PriceChangeRepository inMemoryHistory(List<PriceChange> store) {
        return (PriceChangeRepository) Proxy.newProxyInstance(
                PriceChangeRepository.class.getClassLoader(),
                new Class<?>[]{PriceChangeRepository.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "latestEffective", "findFirstByProductIdAndEffectiveAtLessThanEqualOrderByEffectiveAtDescRevisionDesc" -> {
                        var pid = (ProductIdentifier) args[0];
                        var at = (Instant) args[1];
                        yield store.stream()
                                .filter(c -> c.getProductId().equals(pid) && !c.getEffectiveAt().isAfter(at))
                                .max(Comparator.comparing(PriceChange::getEffectiveAt)
                                        .thenComparingLong(PriceChange::getRevision));
                    }
                    case "latestPending", "findFirstByProductIdAndEffectiveAtGreaterThanOrderByEffectiveAtAscRevisionDesc" -> {
                        var pid = (ProductIdentifier) args[0];
                        var at = (Instant) args[1];
                        yield store.stream()
                                .filter(c -> c.getProductId().equals(pid) && c.getEffectiveAt().isAfter(at))
                                .min(Comparator.comparing(PriceChange::getEffectiveAt)
                                        .thenComparing(Comparator.comparingLong(PriceChange::getRevision).reversed()));
                    }
                    case "lastRevision" -> {
                        var pid = (ProductIdentifier) args[0];
                        yield store.stream()
                                .filter(c -> c.getProductId().equals(pid))
                                .mapToLong(PriceChange::getRevision)
                                .max()
                                .orElse(0L);
                    }
                    case "save" -> {
                        var c = (PriceChange) args[0];
                        store.add(c);
                        yield c;
                    }
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }
}
