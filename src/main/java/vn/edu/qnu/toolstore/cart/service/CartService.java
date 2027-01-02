package vn.edu.qnu.toolstore.cart.service;

import org.springframework.modulith.NamedInterface;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import vn.edu.qnu.toolstore.account.AccountAccessService;
import vn.edu.qnu.toolstore.account.AccountContext;
import vn.edu.qnu.toolstore.account.AccountRoles;
import vn.edu.qnu.toolstore.cart.CartCheckoutGuard;
import vn.edu.qnu.toolstore.cart.domain.StaffCart;
import vn.edu.qnu.toolstore.cart.repository.StaffCartRepository;
import vn.edu.qnu.toolstore.inventory.InventoryStockAccess;
import vn.edu.qnu.toolstore.product.ProductCatalogService;

@Service
@NamedInterface(name = "service", propagate = false)
public class CartService {

    private final AccountAccessService access;
    private final StaffCartRepository carts;
    private final CartCheckoutGuard checkout;
    private final CartInspection inspection;
    private final CartMutation mutation;
    private final ProductCatalogService catalog;
    private final InventoryStockAccess stock;
    private final Clock clock;

    CartService(AccountAccessService access, StaffCartRepository carts, CartCheckoutGuard checkout,
                CartInspection inspection, ProductCatalogService catalog, InventoryStockAccess stock,
                @Qualifier("toolStoreClock") Clock clock) {
        this.access = access;
        this.carts = carts;
        this.checkout = checkout;
        this.inspection = inspection;
        this.catalog = catalog;
        this.stock = stock;
        this.clock = clock;
        this.mutation = new CartMutation(carts, new CartProjection());
    }

    /** MC-CART-01: khóa tài khoản trước giỏ; chỉ tạo nếu chưa có. Không ghi lại giá hoặc lượng khi xem. */
    @Transactional
    public CartView view(AccountContext ctx) {
        var current = requireStaff(ctx);
        var cart = lockOrCreateOwnCart();
        var active = checkout.active(cart.getCartId(), sessionId());
        return inspectWithActive(cart, clock.instant(), active);
    }

    /** MC-CART-02: đọc receipt trước kiểm lượt, giữ transaction qua bước inspect toàn bộ giỏ. */
    @Transactional
    public CartView mutate(AccountContext ctx, CartCommand cmd) {
        requireStaff(ctx);
        Objects.requireNonNull(cmd);
        var cart = lockOrCreateOwnCart();
        var asOf = clock.instant();
        boolean replay = mutation.replayOrValidateVersion(cart, cmd);
        var active = checkout.active(cart.getCartId(), sessionId());
        if (replay) return inspectWithActive(cart, asOf, active);
        if (active.frozen()) throw new IllegalStateException("Cần kết thúc lượt thanh toán trước khi sửa giỏ");
        switch (cmd.action()) {
            case ADD, SET -> mutation.applyQuantityFromCatalog(cart, cmd, asOf, catalog, stock);
            case REMOVE, CLEAR -> mutation.applyRemoval(cart, cmd);
        }
        // Nếu đọc giá/tồn hoặc tính tổng thất bại, cả giỏ và receipt rollback.
        return inspectWithActive(cart, asOf, active);
    }

    /** MC-CART-03: SALE đã khóa và kiểm chủ giỏ, dùng một thời điểm server cho mọi dòng. */
    @Transactional(propagation = Propagation.MANDATORY)
    public CartView inspect(StaffCart cart, Instant asOf) {
        return inspection.inspect(cart, asOf, Map.of());
    }

    private CartView inspectWithActive(StaffCart cart, Instant asOf, CartCheckoutGuard.Active active) {
        var view = inspection.inspect(cart, asOf, active.heldPrices());
        return new CartView(view.cartId(), view.version(), view.asOf(), view.lines(), view.totalVnd(),
                view.eligible(), active.open(), active.processing());
    }

    private AccountContext requireStaff(AccountContext ctx) {
        var current = access.requireRole(AccountRoles.STAFF);
        if (ctx == null || !current.id().equals(ctx.id()) || !current.role().equals(ctx.role())
                || current.securityVersion() != ctx.securityVersion() || ctx.mustChangePassword()) {
            throw new AccessDeniedException("Không có quyền thao tác giỏ hàng");
        }
        return current;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    StaffCart lockOrCreateOwnCart() {
        var ctx = access.requireRole(AccountRoles.STAFF);
        access.recheckForWrite(ctx);
        return carts.lockByOwner(ctx.id()).orElseGet(() -> carts.save(new StaffCart(ctx.id())));
    }

    @Transactional(propagation = Propagation.MANDATORY)
    Optional<StaffCart> lockOwnCart() {
        var ctx = access.requireRole(AccountRoles.STAFF);
        access.recheckForWrite(ctx);
        return carts.lockByOwner(ctx.id());
    }

    private static String sessionId() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
            var session = attributes.getRequest().getSession(false);
            if (session != null) return session.getId();
        }
        throw new AccessDeniedException("Phiên đăng nhập không hợp lệ");
    }
}
