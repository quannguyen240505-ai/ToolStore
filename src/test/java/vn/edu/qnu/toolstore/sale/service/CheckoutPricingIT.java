package vn.edu.qnu.toolstore.sale.service;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.salespointframework.catalog.Product.ProductIdentifier;
import org.salespointframework.useraccount.UserAccount.UserAccountIdentifier;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;
import vn.edu.qnu.toolstore.cart.domain.CartLine;
import vn.edu.qnu.toolstore.cart.domain.StaffCart;
import vn.edu.qnu.toolstore.product.ProductNotFoundException;
import vn.edu.qnu.toolstore.product.ProductStatus;
import vn.edu.qnu.toolstore.product.domain.PriceChange;
import vn.edu.qnu.toolstore.product.domain.ToolProduct;
import vn.edu.qnu.toolstore.product.repository.PriceChangeRepository;
import vn.edu.qnu.toolstore.product.repository.ToolProductCatalog;
import vn.edu.qnu.toolstore.sale.domain.CheckoutAttempt;
import vn.edu.qnu.toolstore.sale.domain.PaymentKind;
import vn.edu.qnu.toolstore.support.TestDatabaseGuard;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        useMainMethod = SpringBootTest.UseMainMethod.ALWAYS)
@ActiveProfiles("test")
@Import(TestDatabaseGuard.class)
class CheckoutPricingIT {

    // 00:00 theo múi giờ cửa hàng (UTC+7), không phụ thuộc đồng hồ máy chạy test.
    private static final Instant MIDNIGHT = Instant.parse("2026-12-31T17:00:00Z");
    private static final UserAccountIdentifier FIXTURE = UserAccountIdentifier.of("pricing-sale-fixture");

    @Autowired CheckoutPricing pricing;
    @Autowired ToolProductCatalog products;
    @Autowired PriceChangeRepository changes;
    @Autowired TransactionTemplate transactions;

    @Test
    void catalogPriceChangesAtMidnightButAcceptedSnapshotKeepsOldPrice() {
        transactions.executeWithoutResult(tx -> {
            tx.setRollbackOnly();
            var product = product(100_000, ProductStatus.ACTIVE);
            schedule(product, 125_000, 1);
            var cart = new StaffCart(FIXTURE);
            cart.put(new CartLine(product.getId(), product.getSku(), 2, 100_000));

            var before = pricing.read(cart, MIDNIGHT.minusSeconds(1));
            assertEquals(200_000, before.totalVnd());
            assertFalse(before.priced().getFirst().priceChanged());
            assertTrue(before.matches(pricing.read(cart, MIDNIGHT.minusSeconds(1))));

            var attempt = new CheckoutAttempt(cart.getCartId(), FIXTURE, "fixture-session", UUID.randomUUID(),
                    before.asOf(), before.cartVersion(), before.lines());
            attempt.selectMethod(PaymentKind.CASH);

            var after = pricing.read(cart, MIDNIGHT);
            assertEquals(250_000, after.totalVnd());
            assertTrue(after.priced().getFirst().priceChanged());
            assertFalse(after.matches(before));
            assertEquals(200_000, attempt.getTotalVnd());
            assertEquals(100_000, attempt.lines().getFirst().getUnitPriceVnd());
            assertEquals(100_000, cart.lines().getFirst().getLastSeenUnitPriceVnd());
            assertEquals(100_000, product.initialPriceVnd());
        });
    }

    @Test
    void equalTotalWithChangedLinePricesStillRequiresNewConfirmation() {
        transactions.executeWithoutResult(tx -> {
            tx.setRollbackOnly();
            var a = product(100_000, ProductStatus.ACTIVE);
            var b = product(200_000, ProductStatus.ACTIVE);
            schedule(a, 125_000, 1);
            schedule(b, 175_000, 1);
            var cart = new StaffCart(FIXTURE);
            cart.put(new CartLine(a.getId(), a.getSku(), 1, 100_000));
            cart.put(new CartLine(b.getId(), b.getSku(), 1, 200_000));
            var before = pricing.read(cart, MIDNIGHT.minusSeconds(1));
            var after = pricing.read(cart, MIDNIGHT);
            assertEquals(before.totalVnd(), after.totalVnd());
            assertEquals(2, after.priced().stream().filter(CheckoutPricing.PricedLine::priceChanged).count());
            assertFalse(after.matches(before));
            assertTrue(after.matches(pricing.read(cart, MIDNIGHT)));
        });
    }

    @Test
    void inactiveAndMissingProductsCannotBecomeValidPriceConfirmation() {
        transactions.executeWithoutResult(tx -> {
            tx.setRollbackOnly();
            var product = product(50_000, ProductStatus.INACTIVE);
            var cart = new StaffCart(FIXTURE);
            cart.put(new CartLine(product.getId(), product.getSku(), 1, 50_000));
            var review = pricing.read(cart, MIDNIGHT);
            assertEquals(ProductStatus.INACTIVE, review.priced().getFirst().product().status());
            assertFalse(review.matches(review));
            var empty = pricing.read(new StaffCart(FIXTURE), MIDNIGHT);
            assertEquals(0, empty.totalVnd());
            assertFalse(empty.matches(empty));
            cart.put(new CartLine(ProductIdentifier.of("missing-" + UUID.randomUUID()), "MISSING", 1, 10_000));
            assertThrows(ProductNotFoundException.class, () -> pricing.read(cart, MIDNIGHT));
        });
    }

    @Test
    void samePriceAndQuantityAfterCartMutationStillInvalidatesPreviousVersion() {
        transactions.executeWithoutResult(tx -> {
            tx.setRollbackOnly();
            var product = product(85_000, ProductStatus.ACTIVE);
            var cart = new StaffCart(FIXTURE);
            var line = new CartLine(product.getId(), product.getSku(), 1, 85_000);
            cart.put(line);
            var preview = pricing.read(cart, MIDNIGHT);
            // Giỏ thay đổi rồi trở về đúng nội dung cũ không được dùng lại preview.
            cart.put(new CartLine(product.getId(), product.getSku(), 2, 85_000));
            cart.put(line);
            var current = pricing.read(cart, MIDNIGHT);
            assertEquals(preview.totalVnd(), current.totalVnd());
            assertNotEquals(preview.cartVersion(), current.cartVersion());
            assertFalse(current.matches(preview));
            assertTrue(current.matches(pricing.read(cart, MIDNIGHT)));
        });
    }

    @Test
    void priceReviewIsImmutableAndUsesSameInstantForAllProducts() {
        transactions.executeWithoutResult(tx -> {
            tx.setRollbackOnly();
            var first = product(100_000, ProductStatus.ACTIVE);
            var second = product(150_000, ProductStatus.ACTIVE);
            var cart = new StaffCart(FIXTURE);
            cart.put(new CartLine(first.getId(), first.getSku(), 1, 100_000));
            cart.put(new CartLine(second.getId(), second.getSku(), 2, 150_000));
            var review = pricing.read(cart, MIDNIGHT);
            assertEquals(400_000, review.totalVnd());
            assertTrue(review.priced().stream().allMatch(line -> MIDNIGHT.equals(line.product().asOf())));
            assertThrows(UnsupportedOperationException.class, () -> review.priced().clear());
            assertThrows(UnsupportedOperationException.class, () -> review.lines().clear());
            cart.clear();
            assertEquals(2, review.lines().size());
            assertEquals(400_000, review.totalVnd());
            assertFalse(pricing.read(cart, MIDNIGHT).matches(review));
        });
    }

    private ToolProduct product(long price, ProductStatus status) {
        return products.save(new ToolProduct("QA-" + UUID.randomUUID(), "Dụng cụ kiểm thử", price,
                "Kìm", "Cái", "Kiểm thử", "fixture.png", null, null, null, Map.of(), status));
    }

    private void schedule(ToolProduct product, long price, long revision) {
        changes.save(new PriceChange(product.getId(), revision, price, FIXTURE, "Fixture giá",
                MIDNIGHT.minusSeconds(3600), MIDNIGHT));
    }
}

