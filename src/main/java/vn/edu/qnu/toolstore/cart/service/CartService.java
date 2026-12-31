package vn.edu.qnu.toolstore.cart.service;

import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import vn.edu.qnu.toolstore.account.AccountAccessService;
import vn.edu.qnu.toolstore.account.domain.AccountRoles;
import vn.edu.qnu.toolstore.cart.domain.StaffCart;
import vn.edu.qnu.toolstore.cart.repository.StaffCartRepository;

@Service
public class CartService {

    private final AccountAccessService access;
    private final StaffCartRepository carts;

    CartService(AccountAccessService access, StaffCartRepository carts) {
        this.access = access;
        this.carts = carts;
    }

    // MC-CART-01: chỉ tạo khi chưa có giỏ; khóa ACC trước giỏ để hai phiên cùng
    // tài khoản không tạo hai giỏ. Không nhận ownerId hoặc context từ request.
    @Transactional(propagation = Propagation.MANDATORY)
    StaffCart lockOrCreateOwnCart() {
        var ctx = access.requireRole(AccountRoles.STAFF);
        access.recheckForWrite(ctx);
        return carts.lockByOwner(ctx.id()).orElseGet(() -> carts.save(new StaffCart(ctx.id())));
    }

    // MC-CART-02: thao tác ghi phải dùng giỏ hiện có của chính STAFF. Caller
    // giữ transaction xuyên suốt kiểm tra lượt thanh toán, mutation và inspect.
    @Transactional(propagation = Propagation.MANDATORY)
    Optional<StaffCart> lockOwnCart() {
        var ctx = access.requireRole(AccountRoles.STAFF);
        access.recheckForWrite(ctx);
        return carts.lockByOwner(ctx.id());
    }
}
