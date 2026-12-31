package vn.edu.qnu.toolstore.cart.repository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceException;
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
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import vn.edu.qnu.toolstore.cart.domain.CartLine;
import vn.edu.qnu.toolstore.cart.domain.CartMutationReceipt;
import vn.edu.qnu.toolstore.cart.domain.StaffCart;
import vn.edu.qnu.toolstore.cart.service.CartCommand;
import vn.edu.qnu.toolstore.support.TestDatabaseGuard;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        useMainMethod = SpringBootTest.UseMainMethod.ALWAYS)
@ActiveProfiles("test")
@Import(TestDatabaseGuard.class)
class StaffCartPersistenceIT {

    @Autowired StaffCartRepository carts;
    @Autowired EntityManager entityManager;
    @Autowired PlatformTransactionManager transactionManager;
    @Autowired JdbcTemplate jdbc;

    private TransactionTemplate tx;
    private final UserAccountIdentifier owner = UserAccountIdentifier.of(UUID.randomUUID().toString());
    private final ProductIdentifier product = ProductIdentifier.of(UUID.randomUUID().toString());

    @BeforeEach
    void requireDedicatedDatabase() {
        assertEquals("toolstore_test", jdbc.queryForObject("SELECT DATABASE()", String.class));
        tx = new TransactionTemplate(transactionManager);
        tx.setTimeout(20);
    }

    @Test
    void productionMappingPersistsCartAndReceiptInSameTransaction() {
        tx.executeWithoutResult(status -> {
            status.setRollbackOnly();
            var cart = new StaffCart(owner);
            carts.save(cart);
            var request = UUID.randomUUID();
            var command = new CartCommand(request, 0, CartCommand.Action.ADD, product, 2);
            cart.put(new CartLine(product, "SKU-IT", 2, 85000));
            carts.save(cart);
            carts.saveReceipt(new CartMutationReceipt(cart.getCartId(), request,
                    command.commandHash(), cart.getVersion()));
            entityManager.flush();
            entityManager.clear();

            var locked = carts.lockByOwner(owner).orElseThrow();
            assertEquals(cart.getCartId(), locked.getCartId());
            assertEquals(owner, locked.getOwnerId());
            assertEquals(1, locked.getVersion());
            assertEquals(product, locked.lines().getFirst().getProductId());
            assertEquals(2, locked.lines().getFirst().getQuantity());
            assertEquals(85000, locked.lines().getFirst().getLastSeenUnitPriceVnd());
            var receipt = carts.findReceipt(locked.getCartId(), request).orElseThrow();
            assertEquals(1, receipt.getCommittedVersion());
            assertEquals(command.commandHash(), receipt.getCommandHash());
        });
    }

    @Test
    void rollbackPreservesPreviouslyCommittedCartAndRemovesNewReceipt() {
        var request = UUID.randomUUID();
        UUID cartId = tx.execute(status -> {
            var cart = new StaffCart(owner);
            cart.put(new CartLine(product, "SKU-IT", 1, 85000));
            return carts.save(cart).getCartId();
        });

        try {
            tx.executeWithoutResult(status -> {
                var cart = carts.lockByOwner(owner).orElseThrow();
                cart.put(new CartLine(product, "SKU-IT", 3, 95000));
                var command = new CartCommand(request, 1, CartCommand.Action.SET, product, 3);
                carts.saveReceipt(new CartMutationReceipt(cartId, request,
                        command.commandHash(), cart.getVersion()));
                entityManager.flush();
                status.setRollbackOnly();
            });

            tx.executeWithoutResult(status -> {
                var cart = carts.findById(cartId).orElseThrow();
                assertEquals(1, cart.getVersion());
                assertEquals(1, cart.lines().getFirst().getQuantity());
                assertEquals(85000, cart.lines().getFirst().getLastSeenUnitPriceVnd());
                assertTrue(carts.findReceipt(cartId, request).isEmpty());
            });
        } finally {
            tx.executeWithoutResult(status -> {
                // Chỉ dọn fixture do chính test tạo trong schema test riêng.
                entityManager.createQuery("delete from CartMutationReceipt r where r.cartId = :cartId")
                        .setParameter("cartId", cartId).executeUpdate();
                entityManager.remove(entityManager.find(StaffCart.class, cartId));
            });
        }
    }

    @Test
    void ownerIsUniqueAtDatabaseBoundary() {
        tx.executeWithoutResult(status -> {
            status.setRollbackOnly();
            carts.save(new StaffCart(owner));
            carts.save(new StaffCart(owner));
            assertThrows(PersistenceException.class, entityManager::flush);
        });
        tx.executeWithoutResult(status -> assertTrue(carts.findByOwnerId(owner).isEmpty()));
    }

    @Test
    void requestIdentityIsUniqueWithinCartAndIndependentAcrossCarts() {
        var request = UUID.randomUUID();
        tx.executeWithoutResult(status -> {
            status.setRollbackOnly();
            var one = new StaffCart(owner);
            var two = new StaffCart(UserAccountIdentifier.of(UUID.randomUUID().toString()));
            one.put(new CartLine(product, "SKU-IT", 1, 85000));
            two.put(new CartLine(product, "SKU-IT", 2, 85000));
            carts.save(one);
            carts.save(two);
            var hash = new CartCommand(request, 0, CartCommand.Action.ADD, product, 1).commandHash();
            carts.saveReceipt(new CartMutationReceipt(one.getCartId(), request, hash, 1));
            carts.saveReceipt(new CartMutationReceipt(two.getCartId(), request, hash, 1));
            entityManager.flush();
            entityManager.clear();
            assertTrue(carts.findReceipt(one.getCartId(), request).isPresent());
            assertTrue(carts.findReceipt(two.getCartId(), request).isPresent());
            entityManager.clear();
            carts.saveReceipt(new CartMutationReceipt(one.getCartId(), request, hash, 1));
            assertThrows(PersistenceException.class, entityManager::flush);
        });
    }

    @Test
    void writeLockAndReceiptRequireAnExistingTransaction() {
        assertThrows(IllegalTransactionStateException.class, () -> carts.lockByOwner(owner));
        assertThrows(IllegalTransactionStateException.class, () -> carts.save(new StaffCart(owner)));
    }
}
