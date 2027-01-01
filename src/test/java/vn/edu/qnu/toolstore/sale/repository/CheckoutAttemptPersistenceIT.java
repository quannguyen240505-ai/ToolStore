package vn.edu.qnu.toolstore.sale.repository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceException;
import java.time.Instant;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.salespointframework.catalog.Product.ProductIdentifier;
import org.salespointframework.order.Order.OrderIdentifier;
import org.salespointframework.useraccount.UserAccount.UserAccountIdentifier;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import vn.edu.qnu.toolstore.sale.domain.CheckoutAttempt;
import vn.edu.qnu.toolstore.sale.domain.CheckoutLine;
import vn.edu.qnu.toolstore.sale.domain.CheckoutState;
import vn.edu.qnu.toolstore.sale.domain.PaymentDecision;
import vn.edu.qnu.toolstore.sale.domain.PaymentInfo;
import vn.edu.qnu.toolstore.sale.domain.PaymentKind;
import vn.edu.qnu.toolstore.sale.domain.SaleResult;
import vn.edu.qnu.toolstore.support.TestDatabaseGuard;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        useMainMethod = SpringBootTest.UseMainMethod.ALWAYS)
@ActiveProfiles("test")
@Import(TestDatabaseGuard.class)
class CheckoutAttemptPersistenceIT {

    @Autowired CheckoutAttemptRepository attempts;
    @Autowired EntityManager entityManager;
    @Autowired PlatformTransactionManager transactionManager;
    @Autowired JdbcTemplate jdbc;

    private TransactionTemplate tx;
    private final UserAccountIdentifier owner = UserAccountIdentifier.of(UUID.randomUUID().toString());
    private final ProductIdentifier product = ProductIdentifier.of(UUID.randomUUID().toString());
    private final UUID cartId = UUID.randomUUID();
    private final String sessionId = UUID.randomUUID().toString();
    private static final Instant CONFIRMED = Instant.parse("2026-12-31T16:59:59Z");

    @BeforeEach
    void requireDedicatedSchema() {
        assertEquals("toolstore_test", jdbc.queryForObject("SELECT DATABASE()", String.class));
        tx = new TransactionTemplate(transactionManager);
        tx.setTimeout(20);
    }

    private CheckoutAttempt open(UUID cart, String session) {
        return new CheckoutAttempt(cart, owner, session, UUID.randomUUID(), CONFIRMED, 3,
                List.of(new CheckoutLine(product, "SKU-IT", 2, 125_000)));
    }

    private void payAndAccept(CheckoutAttempt attempt) {
        attempt.selectMethod(PaymentKind.CASH);
        attempt.apply(PaymentDecision.accepted(PaymentInfo.cash(300_000, 50_000)));
        attempt.accept(9);
    }

    @Test
    void persistsSnapshotAndOptionalPaymentAndFindsOnlyOpenForSession() {
        tx.executeWithoutResult(status -> {
            status.setRollbackOnly();
            var attempt = attempts.save(open(cartId, sessionId));
            var other = attempts.save(open(UUID.randomUUID(), sessionId + "-other"));
            var id = attempt.getAttemptId();
            entityManager.flush();
            entityManager.clear();

            attempt = attempts.findActive(cartId).orElseThrow();
            assertEquals(id, attempt.getAttemptId());
            assertEquals(owner, attempt.getOwnerId());
            assertEquals(CONFIRMED, attempt.getConfirmedAt());
            assertEquals(3, attempt.getConfirmedCartVersion());
            assertEquals(250_000, attempt.getTotalVnd());
            assertEquals(product, attempt.lines().getFirst().getProductId());
            assertEquals("SKU-IT", attempt.lines().getFirst().getSku());
            assertNull(attempt.getPayment());
            assertNull(attempt.getResult());
            assertEquals(List.of(id), attempts.findOpenBySessionId(sessionId).stream()
                    .map(CheckoutAttempt::getAttemptId).toList());
            assertNotEquals(other.getAttemptId(), id);
        });
    }

    @Test
    void databaseRejectsTwoActiveAttemptsForSameCart() {
        tx.executeWithoutResult(status -> {
            status.setRollbackOnly();
            attempts.save(open(cartId, sessionId));
            attempts.save(open(cartId, sessionId + "-other"));
            assertThrows(PersistenceException.class, entityManager::flush);
        });
        tx.executeWithoutResult(status -> assertTrue(attempts.findActive(cartId).isEmpty()));
    }

    @Test
    void endedAndCompletedAttemptsReleaseActiveSlotAndRetainHistory() {
        tx.executeWithoutResult(status -> {
            status.setRollbackOnly();
            var first = attempts.save(open(cartId, sessionId));
            UUID firstId = first.getAttemptId();
            entityManager.flush();
            first.end();
            // Repository flush transition trước INSERT tiếp theo, không buộc Service dùng EntityManager.
            var second = attempts.save(open(cartId, sessionId));
            UUID secondId = second.getAttemptId();
            payAndAccept(second);
            entityManager.flush();
            assertEquals(secondId, attempts.findActive(cartId).orElseThrow().getAttemptId());
            assertTrue(attempts.findOpenBySessionId(sessionId).isEmpty());
            second.complete(SaleResult.completed(secondId, OrderIdentifier.of("ORDER-IT"), "DH-ABCD1234"));
            entityManager.flush();
            entityManager.clear();
            assertTrue(attempts.findActive(cartId).isEmpty());
            var stored = attempts.findById(secondId).orElseThrow();
            assertEquals(CheckoutState.COMPLETED, stored.getState());
            assertEquals(9L, stored.getAcceptedSecurityVersion());
            assertEquals("DH-ABCD1234", stored.getResult().getOrderCode());
            assertEquals(OrderIdentifier.of("ORDER-IT"), stored.getResult().getOrderId());
            assertEquals(50_000L, stored.getPayment().getChangeVnd());
            assertEquals(CheckoutState.ENDED, attempts.findById(firstId).orElseThrow().getState());
            assertNull(attempts.findById(firstId).orElseThrow().getPayment());
            attempts.save(open(cartId, sessionId + "-next"));
            entityManager.flush();
        });
    }

    @Test
    void rollbackKeepsProcessingAfterCommittedT1AndFailedOnlyInNewTransaction() {
        UUID id = tx.execute(status -> {
            var attempt = attempts.save(open(cartId, sessionId));
            payAndAccept(attempt);
            return attempt.getAttemptId();
        });
        assertNotNull(id);
        try {
            tx.executeWithoutResult(status -> {
                var attempt = attempts.lockById(id);
                attempt.complete(SaleResult.completed(id, OrderIdentifier.of("ROLLBACK-ORDER"), "DH-ROLL1234"));
                entityManager.flush();
                status.setRollbackOnly();
            });
            tx.executeWithoutResult(status -> {
                var attempt = attempts.lockById(id);
                assertEquals(CheckoutState.PROCESSING, attempt.getState());
                assertNull(attempt.getResult());
                assertEquals(id, attempts.findActive(cartId).orElseThrow().getAttemptId());
                assertTrue(attempts.findOpenBySessionId(sessionId).isEmpty());
                // Test đã xác định rollback; không mô phỏng chứng cứ recovery bằng timeout.
                attempt.fail("T2 rollback đã xác định");
            });
            tx.executeWithoutResult(status -> {
                var attempt = attempts.findById(id).orElseThrow();
                assertEquals(CheckoutState.FAILED, attempt.getState());
                assertEquals("T2 rollback đã xác định", attempt.getResult().getMessage());
                assertNull(attempt.getResult().getOrderId());
                assertTrue(attempts.findActive(cartId).isEmpty());
            });
        } finally {
            remove(id);
        }
    }

    @Test
    void competingCallerRefreshesStaleOpenAndCannotAcceptTwice() throws Exception {
        UUID id = tx.execute(status -> {
            var attempt = attempts.save(open(cartId, sessionId));
            attempt.selectMethod(PaymentKind.CASH);
            attempt.apply(PaymentDecision.accepted(PaymentInfo.cash(250_000, 0)));
            return attempt.getAttemptId();
        });
        assertNotNull(id);
        var initialRead = new CountDownLatch(1);
        var firstCommitted = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var contender = pool.submit(() -> tx.executeWithoutResult(status -> {
                assertEquals(CheckoutState.OPEN, attempts.findById(id).orElseThrow().getState());
                initialRead.countDown();
                await(firstCommitted);
                var refreshed = attempts.lockById(id);
                assertEquals(CheckoutState.PROCESSING, refreshed.getState());
                assertEquals(9L, refreshed.getAcceptedSecurityVersion());
                assertThrows(IllegalStateException.class, () -> refreshed.accept(10));
                assertThrows(IllegalStateException.class, refreshed::end);
            }));
            var first = pool.submit(() -> {
                await(initialRead);
                try {
                    tx.executeWithoutResult(status -> attempts.lockById(id).accept(9));
                } finally {
                    firstCommitted.countDown();
                }
            });
            first.get(15, TimeUnit.SECONDS);
            contender.get(15, TimeUnit.SECONDS);
            tx.executeWithoutResult(status -> {
                assertEquals(CheckoutState.PROCESSING, attempts.findById(id).orElseThrow().getState());
                assertTrue(attempts.findOpenBySessionId(sessionId).isEmpty());
            });
        } finally {
            firstCommitted.countDown();
            remove(id);
        }
    }

    @Test
    void repositoryRequiresTransactionAndMissingAttemptIsNotAnEmptyCheckout() {
        assertThrows(IllegalTransactionStateException.class, () -> attempts.lockById(UUID.randomUUID()));
        assertThrows(IllegalTransactionStateException.class, () -> attempts.save(open(cartId, sessionId)));
        tx.executeWithoutResult(status -> {
            status.setRollbackOnly();
            var missing = UUID.randomUUID();
            assertTrue(attempts.findById(missing).isEmpty());
            assertThrows(NoSuchElementException.class, () -> attempts.lockById(missing));
        });
    }

    private void remove(UUID id) {
        tx.executeWithoutResult(status -> entityManager.remove(entityManager.find(CheckoutAttempt.class, id)));
    }

    private static void await(CountDownLatch latch) {
        try {
            assertTrue(latch.await(8, TimeUnit.SECONDS), "Hết thời gian chờ luồng kiểm thử");
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new AssertionError("Luồng kiểm thử bị ngắt", ex);
        }
    }
}
