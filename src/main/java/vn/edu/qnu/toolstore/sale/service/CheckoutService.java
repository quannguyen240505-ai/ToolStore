package vn.edu.qnu.toolstore.sale.service;

import java.util.Comparator;
import java.util.Objects;
import java.util.TreeMap;
import java.util.UUID;
import org.salespointframework.useraccount.UserAccount.UserAccountIdentifier;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import vn.edu.qnu.toolstore.account.AccountAccessService;
import vn.edu.qnu.toolstore.account.AccountContext;
import vn.edu.qnu.toolstore.account.domain.AccountRoles;
import vn.edu.qnu.toolstore.cart.repository.StaffCartRepository;
import vn.edu.qnu.toolstore.sale.domain.CheckoutState;
import vn.edu.qnu.toolstore.sale.domain.SaleResult;
import vn.edu.qnu.toolstore.sale.repository.CheckoutAttemptRepository;

@Service
public class CheckoutService {

    private static final Comparator<UUID> ID_ORDER = Comparator.comparing(UUID::toString);

    private final AccountAccessService access;
    private final StaffCartRepository carts;
    private final CheckoutAttemptRepository attempts;

    CheckoutService(AccountAccessService access, StaffCartRepository carts, CheckoutAttemptRepository attempts) {
        this.access = access;
        this.carts = carts;
        this.attempts = attempts;
    }

    // MC-SALE-07: tra cứu bằng phiên hiện hành, không khôi phục page/phiên cũ.
    // Không lộ sự tồn tại của lượt nếu request không đúng chủ.
    @Transactional(readOnly = true)
    public SaleResult result(AccountContext ctx, UUID id) {
        var current = access.requireRole(AccountRoles.STAFF);
        if (ctx == null || !current.id().equals(ctx.id())
                || !current.role().equals(ctx.role())
                || current.securityVersion() != ctx.securityVersion() || ctx.mustChangePassword()) {
            throw new AccessDeniedException("Không có quyền tra cứu lượt thanh toán");
        }
        var attempt = attempts.findById(Objects.requireNonNull(id))
                .filter(candidate -> current.id().equals(candidate.getOwnerId()))
                .orElseThrow(() -> new AccessDeniedException("Không có quyền tra cứu lượt thanh toán"));

        return switch (attempt.getState()) {
            case COMPLETED, FAILED -> Objects.requireNonNull(attempt.getResult(), "Thiếu kết quả đã lưu");
            case OPEN, PROCESSING, ENDED -> SaleResult.status(attempt.getAttemptId(), attempt.getState());
        };
    }

    // MC-SALE-05: nhận session ID từ SessionEndedEvent tin cậy, không phải từ request.
    // Không lấy khóa ACC sau khóa giỏ. Transaction riêng, khóa hết giỏ trước hết lượt.
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void endOpenForSession(String sessionId) {
        if (sessionId == null || sessionId.isBlank()) {
            throw new IllegalArgumentException("Thiếu định danh phiên đã kết thúc");
        }
        var candidates = attempts.findOpenBySessionId(sessionId).stream()
                .map(attempt -> new OpenCandidate(attempt.getAttemptId(), attempt.getCartId(), attempt.getOwnerId()))
                .sorted(Comparator.comparing(OpenCandidate::attemptId, ID_ORDER))
                .toList();

        var ownersByCart = new TreeMap<UUID, UserAccountIdentifier>(ID_ORDER);
        for (var candidate : candidates) {
            var previous = ownersByCart.putIfAbsent(candidate.cartId(), candidate.ownerId());
            if (previous != null && !previous.equals(candidate.ownerId())) {
                throw new IllegalStateException("Chủ giỏ không nhất quán");
            }
        }
        ownersByCart.forEach((cartId, ownerId) -> carts.lockByOwner(ownerId)
                .filter(cart -> cartId.equals(cart.getCartId()))
                .orElseThrow(() -> new IllegalStateException("Không tìm thấy giỏ của lượt thanh toán")));

        for (var candidate : candidates) {
            var attempt = attempts.lockById(candidate.attemptId());
            if (!candidate.cartId().equals(attempt.getCartId())
                    || !candidate.ownerId().equals(attempt.getOwnerId())) {
                throw new IllegalStateException("Lượt thanh toán không nhất quán với giỏ");
            }
            // Sau khi khóa phải đọc lại: T1 có thể đã chuyển OPEN thành PROCESSING.
            if (attempt.getState() == CheckoutState.OPEN && sessionId.equals(attempt.getSessionId())) {
                attempt.end();
                attempts.save(attempt);
            }
        }
    }

    private record OpenCandidate(UUID attemptId, UUID cartId, UserAccountIdentifier ownerId) {
    }
}
