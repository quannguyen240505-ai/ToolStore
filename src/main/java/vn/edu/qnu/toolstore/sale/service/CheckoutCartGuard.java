package vn.edu.qnu.toolstore.sale.service;

import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import vn.edu.qnu.toolstore.cart.CartCheckoutGuard;
import vn.edu.qnu.toolstore.sale.domain.CheckoutLine;
import vn.edu.qnu.toolstore.sale.domain.CheckoutState;
import vn.edu.qnu.toolstore.sale.repository.CheckoutAttemptRepository;

/** Đọc lượt active sau khi CART đã khóa giỏ; không cấp quyền hoặc tạo lượt mới. */
@Component
class CheckoutCartGuard implements CartCheckoutGuard {
    private final CheckoutAttemptRepository attempts;

    CheckoutCartGuard(CheckoutAttemptRepository attempts) { this.attempts = attempts; }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Active active(UUID cartId, String sessionId) {
        return attempts.findActive(cartId).map(attempt -> {
            boolean open = attempt.getState() == CheckoutState.OPEN;
            boolean processing = attempt.getState() == CheckoutState.PROCESSING;
            var held = open && attempt.getSessionId().equals(sessionId)
                    ? attempt.lines().stream().collect(Collectors.toUnmodifiableMap(
                            CheckoutLine::getProductId, CheckoutLine::getUnitPriceVnd))
                    : Map.<org.salespointframework.catalog.Product.ProductIdentifier, Long>of();
            return new Active(open, processing, held);
        }).orElseGet(() -> new Active(false, false, Map.of()));
    }
}
