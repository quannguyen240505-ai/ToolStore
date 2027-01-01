package vn.edu.qnu.toolstore.cart.service;

import java.time.Instant;
import java.util.Objects;
import org.salespointframework.catalog.Product;
import vn.edu.qnu.toolstore.cart.domain.CartLine;
import vn.edu.qnu.toolstore.cart.domain.CartMutationReceipt;
import vn.edu.qnu.toolstore.cart.domain.StaffCart;
import vn.edu.qnu.toolstore.cart.repository.StaffCartRepository;
import vn.edu.qnu.toolstore.inventory.InventoryStockAccess;
import vn.edu.qnu.toolstore.product.ProductCatalogService;
import vn.edu.qnu.toolstore.product.ProductStatus;

final class CartMutation {

    private final StaffCartRepository carts;
    private final CartProjection projection;

    CartMutation(StaffCartRepository carts, CartProjection projection) {
        this.carts = Objects.requireNonNull(carts);
        this.projection = Objects.requireNonNull(projection);
    }

    // MC-CART-02: CartService gọi sau khi ACC xác thực/khóa tài khoản và khóa giỏ.
    // Retry đã commit phải được nhận diện trước khi kiểm version hoặc lượt đang thanh toán.
    boolean replayOrValidateVersion(StaffCart cart, CartCommand command) {
        var receipt = carts.findReceipt(cart.getCartId(), command.requestId());
        if (receipt.isPresent()) {
            var saved = receipt.get();
            if (!saved.getCommandHash().equals(command.commandHash())) {
                throw new Rejected(Reason.REQUEST_CONFLICT);
            }
            if (saved.getCommittedVersion() > cart.getVersion()) {
                throw new IllegalStateException("Phiên bản biên nhận vượt phiên bản giỏ");
            }
            return true;
        }
        requireVersion(cart, command);
        return false;
    }

    int targetQuantity(StaffCart cart, CartCommand command) {
        var line = findLine(cart, command);
        return switch (command.action()) {
            case ADD -> {
                try {
                    yield Math.addExact(line == null ? 0 : line.getQuantity(), command.quantity());
                } catch (ArithmeticException exception) {
                    throw new Rejected(Reason.QUANTITY_OVERFLOW);
                }
            }
            case SET -> {
                if (line == null) {
                    throw new Rejected(Reason.LINE_NOT_FOUND);
                }
                yield command.quantity();
            }
            default -> throw new IllegalArgumentException("Thao tác không thay đổi số lượng");
        };
    }

    // MC-CART-02: đọc nguồn giá và tồn thật theo contract sau khi khóa ACC/giỏ,
    // kiểm receipt, version và không có lượt OPEN/PROCESSING.
    void applyQuantityFromCatalog(StaffCart cart, CartCommand command, Instant asOf,
            ProductCatalogService catalog, InventoryStockAccess stock) {
        requireVersion(cart, command);
        targetQuantity(cart, command);
        var pid = command.productId();
        var snapshot = catalog.getSaleProduct(pid, Objects.requireNonNull(asOf));
        if (!pid.equals(snapshot.productId()) || !asOf.equals(snapshot.asOf())) {
            throw new IllegalStateException("Thông tin danh mục không khớp yêu cầu");
        }
        if (snapshot.status() != ProductStatus.ACTIVE) {
            throw new Rejected(Reason.NOT_FOR_SALE);
        }
        var available = stock.readStock(pid, snapshot.sku(), snapshot.name(), false);
        // getProduct chỉ dùng để chiếu quantity qua Salespoint Cart; không lấy giá native.
        var product = catalog.getProduct(pid);
        applyQuantity(cart, command, product, snapshot.sku(), snapshot.unitPriceVnd(),
                true, available.quantity());
    }

    // Chỉ gọi cho request mới sau khi CartService xác nhận không có OPEN/PROCESSING.
    // Các dữ liệu sản phẩm/tồn phải lấy từ PRD/INV phía máy chủ, trong transaction của caller.
    void applyQuantity(StaffCart cart, CartCommand command, Product product, String sku,
                       long currentPriceVnd, boolean selling, int availableQuantity) {
        requireVersion(cart, command);
        Objects.requireNonNull(product);
        if (!product.getId().equals(command.productId())) {
            throw new IllegalArgumentException("Sản phẩm không khớp thao tác");
        }
        if (availableQuantity < 0) {
            throw new IllegalArgumentException("Dữ liệu tồn không hợp lệ");
        }
        int target = targetQuantity(cart, command);
        if (!selling) {
            throw new Rejected(Reason.NOT_FOR_SALE);
        }
        if (availableQuantity < target) {
            throw new Rejected(availableQuantity == 0 ? Reason.OUT_OF_STOCK : Reason.INSUFFICIENT_STOCK);
        }
        var old = findLine(cart, command);
        int projected = projection.targetQuantity(old, product, target);
        projection.lineTotalVnd(currentPriceVnd, projected);
        cart.put(new CartLine(product.getId(), sku, projected, currentPriceVnd));
        persist(cart, command);
    }

    // REMOVE/CLEAR không cần đọc PRD/INV: dòng ngừng bán hoặc hết tồn vẫn phải xóa được.
    void applyRemoval(StaffCart cart, CartCommand command) {
        requireVersion(cart, command);
        switch (command.action()) {
            case REMOVE -> {
                if (findLine(cart, command) == null) {
                    throw new Rejected(Reason.LINE_NOT_FOUND);
                }
                cart.remove(command.productId());
            }
            case CLEAR -> cart.clear();
            default -> throw new IllegalArgumentException("Thao tác không phải xóa giỏ hàng");
        }
        persist(cart, command);
    }

    private void persist(StaffCart cart, CartCommand command) {
        // Cùng transaction: không catch lỗi lưu hay ghi receipt ở transaction riêng.
        // CartService phải inspect lại toàn bộ giỏ và tính tổng từ giá hiện hành
        // trước commit. Lỗi truy xuất hoặc tràn tổng phải rollback cả giỏ và receipt.
        carts.save(cart);
        carts.saveReceipt(new CartMutationReceipt(cart.getCartId(), command.requestId(),
                command.commandHash(), cart.getVersion()));
    }

    private static CartLine findLine(StaffCart cart, CartCommand command) {
        return cart.lines().stream().filter(line -> line.getProductId().equals(command.productId()))
                .findFirst().orElse(null);
    }

    private static void requireVersion(StaffCart cart, CartCommand command) {
        if (cart.getVersion() != command.expectedVersion()) {
            throw new Rejected(Reason.STALE_VERSION);
        }
    }

    enum Reason {
        REQUEST_CONFLICT, STALE_VERSION, LINE_NOT_FOUND, QUANTITY_OVERFLOW,
        NOT_FOR_SALE, OUT_OF_STOCK, INSUFFICIENT_STOCK
    }

    static final class Rejected extends RuntimeException {

        private final Reason reason;

        Rejected(Reason reason) {
            super(reason.name());
            this.reason = reason;
        }

        Reason reason() {
            return reason;
        }
    }
}

