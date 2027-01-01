package vn.edu.qnu.toolstore.sale.service;

import java.util.Objects;
import java.util.Locale;
import java.time.Clock;
import jakarta.persistence.EntityManager;
import org.salespointframework.order.Order;
import org.salespointframework.order.OrderManagement;
import org.springframework.beans.factory.annotation.Qualifier;
import vn.edu.qnu.toolstore.inventory.InventoryStockAccess;
import vn.edu.qnu.toolstore.sale.domain.SaleResult;
import vn.edu.qnu.toolstore.sale.domain.ToolStoreOrder;
import java.util.UUID;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import vn.edu.qnu.toolstore.account.AccountAccessService;
import vn.edu.qnu.toolstore.account.AccountContext;
import vn.edu.qnu.toolstore.account.AccountRoles;
import vn.edu.qnu.toolstore.cart.domain.StaffCart;
import vn.edu.qnu.toolstore.cart.repository.StaffCartRepository;
import vn.edu.qnu.toolstore.sale.domain.CheckoutAttempt;
import vn.edu.qnu.toolstore.sale.domain.CheckoutState;
import vn.edu.qnu.toolstore.sale.repository.CheckoutAttemptRepository;

@Service
public class SaleFinalizer {

    private final AccountAccessService access;
    private final StaffCartRepository carts;
    private final CheckoutAttemptRepository attempts;

    private final SaleStockGuard stockGuard;
    private final InventoryStockAccess inventory;
    private final OrderManagement<Order> orders;
    private final EntityManager entityManager;
    private final Clock clock;

    SaleFinalizer(AccountAccessService access, StaffCartRepository carts, CheckoutAttemptRepository attempts,
            SaleStockGuard stockGuard, InventoryStockAccess inventory, OrderManagement<Order> orders,
            EntityManager entityManager, @Qualifier("toolStoreClock") Clock clock) {
        this.access = access;
        this.carts = carts;
        this.attempts = attempts;
        this.stockGuard = stockGuard;
        this.inventory = inventory;
        this.orders = orders;
        this.entityManager = entityManager;
        this.clock = clock;
    }

    // MC-SALE-08: bước đầu của T2, chỉ dùng nội bộ sau khi T1 đã commit.
    // Không tạo đơn/trừ tồn ở đây; caller sẽ khóa PRD, INV rồi ghi nguyên tử
    // trong chính transaction này. Không sử dụng servlet session hay dữ liệu client.
    @Transactional(propagation = Propagation.MANDATORY)
    LockedCheckout lockAcceptedCheckout(UUID id, AccountContext accepted) {
        var candidate = attempts.findById(Objects.requireNonNull(id))
                .orElseThrow(() -> new AccessDeniedException("Không có lượt thanh toán được tiếp nhận"));
        if (accepted == null || !AccountRoles.STAFF.equals(accepted.role())
                || accepted.mustChangePassword() || !candidate.getOwnerId().equals(accepted.id())
                || candidate.getAcceptedSecurityVersion() == null
                || candidate.getAcceptedSecurityVersion() != accepted.securityVersion()) {
            throw new AccessDeniedException("Context không khớp lượt thanh toán đã tiếp nhận");
        }
        if (candidate.getState() != CheckoutState.PROCESSING) {
            throw new IllegalStateException("Lượt thanh toán không ở trạng thái đang xử lý");
        }

        // T2 dùng context nội bộ riêng từ dữ liệu đã lưu, ACC khóa/đọc tên hiện hành.
        var ownerId = candidate.getOwnerId();
        var cartId = candidate.getCartId();
        var seller = new AccountContext(ownerId, null, AccountRoles.STAFF,
                candidate.getAcceptedSecurityVersion(), false);
        access.recheckForWrite(seller);
        if (seller.fullName() == null || seller.fullName().isBlank()) {
            throw new IllegalStateException("Không có tên người bán hợp lệ");
        }

        var cart = carts.lockByOwner(ownerId).filter(value -> cartId.equals(value.getCartId()))
                .orElseThrow(() -> new IllegalStateException("Không tìm thấy giỏ của lượt đã tiếp nhận"));
        var attempt = attempts.lockById(id);
        if (!ownerId.equals(attempt.getOwnerId()) || !cartId.equals(attempt.getCartId())) {
            throw new IllegalStateException("Lượt thanh toán không khớp chủ và giỏ đã khóa");
        }
        attempt.verifyAcceptedForFinalization(cart.getVersion(), seller.securityVersion());
        return new LockedCheckout(cart, attempt, seller);
    }

    /** MC-SALE-08: T2 duy nhất, bao gồm native event giảm tồn và ghi metadata. */
    @Transactional(propagation = Propagation.MANDATORY)
    SaleResult finalizeAccepted(UUID id, AccountContext accepted) {
        var locked = lockAcceptedCheckout(id, accepted);
        var attempt = locked.attempt();
        CheckoutService.verifyCartSnapshot(locked.cart(), attempt);
        if (hasOrder(id)) throw new IllegalStateException("Đã tồn tại đơn cho lượt này");
        var products = stockGuard.lockAndValidate(attempt.lines(), attempt.getConfirmedAt());
        // Mã độc lập với thông tin khách hàng; unique constraint là hàng rào cuối.
        String code = "DH-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(Locale.ROOT);
        var order = new ToolStoreOrder(id, code, locked.seller().id(), locked.seller().fullName(),
                clock.instant(), attempt.getPayment());
        for (var product : products) {
            var line = attempt.lines().stream().filter(item -> item.getProductId().equals(product.productId()))
                    .findFirst().orElseThrow();
            order.addLockedLine(line, product.name());
        }
        order.verifyReady(attempt.getTotalVnd());
        entityManager.persist(order);
        if (!orders.payOrder(order)) throw new IllegalStateException("Salespoint không ghi nhận thanh toán");
        // Listener native giảm tồn đúng một lần. Không gọi decreaseQuantity ở SALE.
        orders.completeOrder(order);
        if (!order.isCompleted()) throw new IllegalStateException("Đơn chưa hoàn tất");
        for (var product : products) inventory.recordStockChange(product.productId());
        locked.cart().clear();
        carts.save(locked.cart());
        var result = SaleResult.completed(id, order.getId(), order.getOrderCode());
        attempt.complete(result);
        attempts.save(attempt);
        entityManager.flush();
        return result;
    }

    /** MC-SALE-09: chỉ được caller gọi sau khi TransactionSynchronization xác nhận rollback. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    SaleResult markFailed(UUID id, String reason) {
        var candidate = attempts.findById(id).orElseThrow();
        carts.lockByOwner(candidate.getOwnerId()).filter(cart -> cart.getCartId().equals(candidate.getCartId()))
                .orElseThrow();
        var attempt = attempts.lockById(id);
        if (attempt.getState() == CheckoutState.COMPLETED || attempt.getState() == CheckoutState.FAILED) {
            return Objects.requireNonNull(attempt.getResult());
        }
        if (attempt.getState() != CheckoutState.PROCESSING) {
            throw new IllegalStateException("Không thể đánh dấu thất bại cho lượt chưa tiếp nhận");
        }
        if (hasOrder(id)) {
            // Không tự sửa dữ liệu khi bằng chứng về kết quả không nhất quán.
            return SaleResult.status(id, CheckoutState.PROCESSING);
        }
        attempt.fail(reason);
        attempts.save(attempt);
        return attempt.getResult();
    }

    private boolean hasOrder(UUID id) {
        return entityManager.createQuery("select count(o) from ToolStoreOrder o where o.attemptId = :id", Long.class)
                .setParameter("id", id).getSingleResult() > 0;
    }

    record LockedCheckout(StaffCart cart, CheckoutAttempt attempt, AccountContext seller) {
    }
}

