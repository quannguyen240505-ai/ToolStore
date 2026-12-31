package vn.edu.qnu.toolstore.sale.service;

import java.util.Objects;
import java.util.UUID;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import vn.edu.qnu.toolstore.account.AccountAccessService;
import vn.edu.qnu.toolstore.account.AccountContext;
import vn.edu.qnu.toolstore.account.domain.AccountRoles;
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

    SaleFinalizer(AccountAccessService access, StaffCartRepository carts, CheckoutAttemptRepository attempts) {
        this.access = access;
        this.carts = carts;
        this.attempts = attempts;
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

    record LockedCheckout(StaffCart cart, CheckoutAttempt attempt, AccountContext seller) {
    }
}
