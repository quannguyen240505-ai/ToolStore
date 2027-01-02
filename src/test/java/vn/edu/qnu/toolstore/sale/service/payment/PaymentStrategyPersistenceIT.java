package vn.edu.qnu.toolstore.sale.service.payment;

import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.salespointframework.catalog.Product.ProductIdentifier;
import org.salespointframework.useraccount.UserAccount.UserAccountIdentifier;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import vn.edu.qnu.toolstore.sale.domain.CheckoutAttempt;
import vn.edu.qnu.toolstore.sale.domain.CheckoutLine;
import vn.edu.qnu.toolstore.sale.domain.CheckoutState;
import vn.edu.qnu.toolstore.sale.domain.PaymentInput;
import vn.edu.qnu.toolstore.sale.domain.PaymentKind;
import vn.edu.qnu.toolstore.sale.repository.CheckoutAttemptRepository;
import vn.edu.qnu.toolstore.support.TestDatabaseGuard;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        useMainMethod = SpringBootTest.UseMainMethod.ALWAYS)
@ActiveProfiles("test")
@Import(TestDatabaseGuard.class)
class PaymentStrategyPersistenceIT {

    @Autowired CheckoutAttemptRepository attempts;
    @Autowired EntityManager entityManager;
    @Autowired PlatformTransactionManager transactionManager;
    @Autowired JdbcTemplate jdbc;

    private TransactionTemplate tx;
    private final UUID cartId = UUID.randomUUID();
    private final String sessionId = UUID.randomUUID().toString();

    @BeforeEach
    void requireDedicatedSchema() {
        assertEquals("toolstore_test", jdbc.queryForObject("SELECT DATABASE()", String.class));
        tx = new TransactionTemplate(transactionManager);
        tx.setTimeout(20);
    }

    private CheckoutAttempt open() {
        return new CheckoutAttempt(cartId, UserAccountIdentifier.of(UUID.randomUUID().toString()),
                sessionId, UUID.randomUUID(), Instant.parse("2026-12-31T16:59:59Z"), 3,
                List.of(new CheckoutLine(ProductIdentifier.of(UUID.randomUUID().toString()),
                        "SKU-IT", 2, 125_000)));
    }

    // Chỉ Fixture test cung cấp kết quả, không đăng ký bean mô phỏng thay cho production.
    private TransferStrategy transfer(boolean success, long amount, String code) {
        return new TransferStrategy(new TransferSimulator() {
            @Override
            public SimulationResult simulate(long totalVnd) {
                assertEquals(250_000, totalVnd);
                return new SimulationResult(success, amount, code);
            }
        });
    }

    @Test
    void exactServerTransferRoundTripsWithCashFieldsNull() {
        tx.executeWithoutResult(status -> {
            status.setRollbackOnly();
            var attempt = attempts.save(open());
            var strategy = transfer(true, 250_000, "SIM-IT");
            attempt.selectMethod(strategy.supports());
            attempt.apply(strategy.evaluate(attempt.getTotalVnd(), PaymentInput.transfer()));
            attempt.accept(5);
            UUID id = attempt.getAttemptId();
            entityManager.flush();
            entityManager.clear();

            var stored = attempts.findById(id).orElseThrow();
            assertEquals(CheckoutState.PROCESSING, stored.getState());
            assertEquals(PaymentKind.BANK_TRANSFER, stored.getPayment().getMethod());
            assertEquals("SIM-IT", stored.getPayment().getTransferCode());
            assertNull(stored.getPayment().getCashGivenVnd());
            assertNull(stored.getPayment().getChangeVnd());
            assertNull(stored.getResult());
            assertEquals(250_000, stored.getTotalVnd());
        });
    }

    @Test
    void wrongTransferClearsInformationAndReleasesActiveSlotWithoutOrderResult() {
        tx.executeWithoutResult(status -> {
            status.setRollbackOnly();
            var attempt = attempts.save(open());
            var id = attempt.getAttemptId();
            var cash = new CashStrategy();
            attempt.selectMethod(cash.supports());
            attempt.apply(cash.evaluate(attempt.getTotalVnd(), PaymentInput.cash("300000")));
            entityManager.flush();
            entityManager.clear();

            var locked = attempts.lockById(id);
            var strategy = transfer(true, 249_999, "SIM-WRONG");
            locked.selectMethod(strategy.supports());
            locked.apply(strategy.evaluate(locked.getTotalVnd(), PaymentInput.transfer()));
            entityManager.flush();
            entityManager.clear();

            var stored = attempts.findById(id).orElseThrow();
            assertEquals(CheckoutState.ENDED, stored.getState());
            assertNull(stored.getPayment());
            assertNull(stored.getSelectedMethod());
            assertNull(stored.getResult());
            assertEquals(cartId, stored.getCartId());
            assertEquals(250_000, stored.getTotalVnd());
            assertTrue(attempts.findActive(cartId).isEmpty());
        });
    }

    @Test
    void cashRetryClearsPreviouslyPersistedPaymentAndCanAcceptInSameAttempt() {
        tx.executeWithoutResult(status -> {
            status.setRollbackOnly();
            var attempt = attempts.save(open());
            var cash = new CashStrategy();
            attempt.selectMethod(cash.supports());
            attempt.apply(cash.evaluate(attempt.getTotalVnd(), PaymentInput.cash("300000")));
            var id = attempt.getAttemptId();
            entityManager.flush();
            entityManager.clear();

            var locked = attempts.lockById(id);
            var retry = cash.evaluate(locked.getTotalVnd(), PaymentInput.cash("200000"));
            assertEquals(50_000L, retry.shortfallVnd());
            locked.apply(retry);
            entityManager.flush();
            entityManager.clear();
            var reloaded = attempts.lockById(id);
            assertEquals(CheckoutState.OPEN, reloaded.getState());
            assertNull(reloaded.getPayment());
            assertEquals(250_000, reloaded.getTotalVnd());

            reloaded.apply(cash.evaluate(reloaded.getTotalVnd(), PaymentInput.cash("250000")));
            reloaded.accept(5);
            entityManager.flush();
            entityManager.clear();
            var accepted = attempts.findActive(cartId).orElseThrow();
            assertEquals(id, accepted.getAttemptId());
            assertEquals(CheckoutState.PROCESSING, accepted.getState());
            assertEquals(0L, accepted.getPayment().getChangeVnd());
            assertNull(accepted.getResult());
        });
    }
}
