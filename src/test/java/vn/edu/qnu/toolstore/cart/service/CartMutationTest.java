package vn.edu.qnu.toolstore.cart.service;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.javamoney.moneta.Money;
import org.junit.jupiter.api.Test;
import org.salespointframework.catalog.Product;
import org.salespointframework.useraccount.UserAccount.UserAccountIdentifier;
import vn.edu.qnu.toolstore.cart.domain.CartLine;
import vn.edu.qnu.toolstore.cart.domain.CartMutationReceipt;
import vn.edu.qnu.toolstore.cart.domain.StaffCart;
import vn.edu.qnu.toolstore.cart.repository.StaffCartRepository;
import static org.junit.jupiter.api.Assertions.*;
import static vn.edu.qnu.toolstore.cart.service.CartCommand.Action.*;

class CartMutationTest {

    private final StaffCart cart = new StaffCart(UserAccountIdentifier.of("staff-test"));
    private final Product product = new Product("Búa", Money.of(90000, "VND"));
    private final TestRepository repo = new TestRepository();
    private final CartMutation mutations = new CartMutation(repo, new CartProjection());

    @Test
    void addAccumulatesExactlyOnceAndUsesCurrentPrice() {
        apply(command(ADD, 2), 10, true);
        var add = command(ADD, 3);
        assertEquals(5, mutations.targetQuantity(cart, add));
        apply(add, 10, true);
        assertEquals(1, cart.lines().size());
        assertEquals(5, cart.lines().getFirst().getQuantity());
        assertEquals(85000, cart.lines().getFirst().getLastSeenUnitPriceVnd());
        assertEquals(2, cart.getVersion());
        assertEquals(2, repo.findReceipt(cart.getCartId(), add.requestId()).orElseThrow().getCommittedVersion());
    }

    @Test
    void committedReplayWinsOverStaleVersionAndReturnsCurrentCartWithoutWriting() {
        var original = command(ADD, 2);
        apply(original, 10, true);
        apply(command(SET, 4), 10, true);
        assertTrue(mutations.replayOrValidateVersion(cart, original));
        assertEquals(4, cart.lines().getFirst().getQuantity());
        assertEquals(2, cart.getVersion());
        assertEquals(2, repo.receipts.size());
        assertEquals(2, repo.saves);
    }

    @Test
    void sameRequestDifferentPayloadIsConflictEvenWithOldVersion() {
        var first = command(ADD, 2);
        apply(first, 10, true);
        var changed = new CartCommand(first.requestId(), first.expectedVersion(), ADD, product.getId(), 3);
        reject(CartMutation.Reason.REQUEST_CONFLICT, () -> mutations.replayOrValidateVersion(cart, changed));
        assertEquals(2, cart.lines().getFirst().getQuantity());
        assertEquals(1, cart.getVersion());
    }

    @Test
    void newRequestWithOldVersionIsRejected() {
        var stale = command(ADD, 3);
        apply(command(ADD, 2), 10, true);
        reject(CartMutation.Reason.STALE_VERSION, () -> mutations.replayOrValidateVersion(cart, stale));
        assertEquals(1, repo.receipts.size());
    }

    @Test
    void setUsesTargetAndRequiresExistingLine() {
        reject(CartMutation.Reason.LINE_NOT_FOUND, () -> mutations.targetQuantity(cart, command(SET, 2)));
        apply(command(ADD, 5), 10, true);
        apply(command(SET, 2), 10, true);
        assertEquals(2, cart.lines().getFirst().getQuantity());
        assertEquals(2, cart.getVersion());
    }

    @Test
    void stockAndStatusFailuresNeverSaveOrChangeCart() {
        apply(command(ADD, 2), 10, true);
        var request = command(ADD, 3);
        reject(CartMutation.Reason.INSUFFICIENT_STOCK, () -> apply(request, 4, true));
        reject(CartMutation.Reason.OUT_OF_STOCK, () -> apply(request, 0, true));
        reject(CartMutation.Reason.NOT_FOR_SALE, () -> apply(request, 10, false));
        assertEquals(2, cart.lines().getFirst().getQuantity());
        assertEquals(1, cart.getVersion());
        assertEquals(1, repo.receipts.size());
        assertEquals(1, repo.saves);
    }

    @Test
    void overflowAndInvalidPriceLeaveCartUnchanged() {
        cart.put(new CartLine(product.getId(), "SKU", Integer.MAX_VALUE, 1));
        reject(CartMutation.Reason.QUANTITY_OVERFLOW, () -> mutations.targetQuantity(cart, command(ADD, 1)));
        var set = command(SET, 2);
        assertThrows(ArithmeticException.class, () ->
                mutations.applyQuantity(cart, set, product, "SKU", Long.MAX_VALUE, true, 2));
        assertEquals(Integer.MAX_VALUE, cart.lines().getFirst().getQuantity());
        assertEquals(1, cart.getVersion());
        assertTrue(repo.receipts.isEmpty());
    }

    @Test
    void removeAndClearDoNotNeedProductOrInventoryLookup() {
        apply(command(ADD, 3), 10, true);
        var remove = command(REMOVE, null);
        assertFalse(mutations.replayOrValidateVersion(cart, remove));
        mutations.applyRemoval(cart, remove);
        assertTrue(cart.lines().isEmpty());
        var clear = command(CLEAR, null);
        assertFalse(mutations.replayOrValidateVersion(cart, clear));
        mutations.applyRemoval(cart, clear);
        assertEquals(3, cart.getVersion());
        assertEquals(3, repo.receipts.size());
    }

    private CartCommand command(CartCommand.Action action, Integer quantity) {
        return new CartCommand(UUID.randomUUID(), cart.getVersion(), action,
                action == CLEAR ? null : product.getId(), quantity);
    }

    private void apply(CartCommand command, int stock, boolean selling) {
        assertFalse(mutations.replayOrValidateVersion(cart, command));
        mutations.applyQuantity(cart, command, product, "SKU", 85000, selling, stock);
    }

    private static void reject(CartMutation.Reason reason, Runnable operation) {
        assertEquals(reason, assertThrows(CartMutation.Rejected.class, operation::run).reason());
    }

    // Fixture chỉ dùng trong unit test; không được đăng ký thành Spring bean hay dùng trong production.
    private static final class TestRepository implements StaffCartRepository {

        private final Map<CartMutationReceipt.Key, CartMutationReceipt> receipts = new HashMap<>();
        private int saves;

        @Override public Optional<StaffCart> findByOwnerId(UserAccountIdentifier ownerId) {
            throw new UnsupportedOperationException();
        }
        @Override public Optional<StaffCart> lockByOwner(UserAccountIdentifier ownerId) {
            throw new UnsupportedOperationException();
        }
        @Override public Optional<StaffCart> findById(UUID cartId) {
            throw new UnsupportedOperationException();
        }
        @Override public StaffCart save(StaffCart cart) {
            saves++;
            return cart;
        }
        @Override public Optional<CartMutationReceipt> findReceipt(UUID cartId, UUID requestId) {
            return Optional.ofNullable(receipts.get(new CartMutationReceipt.Key(cartId, requestId)));
        }
        @Override public void saveReceipt(CartMutationReceipt receipt) {
            var key = new CartMutationReceipt.Key(receipt.getCartId(), receipt.getRequestId());
            if (receipts.putIfAbsent(key, receipt) != null) {
                throw new IllegalStateException("Duplicate receipt");
            }
        }
    }
}
