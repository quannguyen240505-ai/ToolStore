package vn.edu.qnu.toolstore.sale.service;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Objects;
import org.salespointframework.catalog.Product.ProductIdentifier;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import vn.edu.qnu.toolstore.cart.domain.StaffCart;
import vn.edu.qnu.toolstore.product.ProductCatalogService;
import vn.edu.qnu.toolstore.product.ProductSnapshot;
import vn.edu.qnu.toolstore.product.ProductStatus;
import vn.edu.qnu.toolstore.sale.domain.CheckoutLine;

/**
 * Phần đọc giá của MC-SALE-01/02. Caller xác thực chủ giỏ, chọn một Instant
 * phía server và kiểm tra INV riêng trước khi mở lượt. Không giữ chỗ tồn.
 */
@Component
class CheckoutPricing {

    private final ProductCatalogService catalog;

    CheckoutPricing(ProductCatalogService catalog) {
        this.catalog = catalog;
    }

    @Transactional(readOnly = true)
    PriceReview read(StaffCart cart, Instant asOf) {
        Objects.requireNonNull(cart);
        Objects.requireNonNull(asOf);

        var priced = cart.lines().stream().map(line -> {
            var product = catalog.getSaleProduct(line.getProductId(), asOf);
            if (!line.getProductId().equals(product.productId()) || !asOf.equals(product.asOf())) {
                throw new IllegalStateException("Snapshot sản phẩm không khớp yêu cầu");
            }
            return new PricedLine(new CheckoutLine(product.productId(), product.sku(),
                    line.getQuantity(), product.unitPriceVnd()), product, line.getLastSeenUnitPriceVnd());
        }).toList();

        long total = 0;
        for (var item : priced) {
            total = Math.addExact(total, item.line().lineTotalVnd());
        }
        return new PriceReview(asOf, cart.getVersion(), priced, total);
    }

    record PricedLine(CheckoutLine line, ProductSnapshot product, long lastSeenUnitPriceVnd) {
        boolean priceChanged() {
            return line.getUnitPriceVnd() != lastSeenUnitPriceVnd;
        }
    }

    /** Chỉ kết luận về giá/danh mục. Không đồng nghĩa đủ tồn để thanh toán. */
    record PriceReview(Instant asOf, long cartVersion, List<PricedLine> priced, long totalVnd) {
        PriceReview {
            priced = List.copyOf(priced);
        }

        List<CheckoutLine> lines() {
            return priced.stream().map(PricedLine::line).toList();
        }

        boolean matches(PriceReview preview) {
            if (preview == null || cartVersion != preview.cartVersion || priced.isEmpty()
                    || totalVnd != preview.totalVnd || priced.size() != preview.priced.size()
                    || priced.stream().anyMatch(item -> item.product().status() != ProductStatus.ACTIVE)
                    || preview.priced.stream().anyMatch(item -> item.product().status() != ProductStatus.ACTIVE)) {
                return false;
            }
            var previous = new HashMap<ProductIdentifier, CheckoutLine>();
            for (var item : preview.priced) {
                if (previous.put(item.line().getProductId(), item.line()) != null) return false;
            }
            // Không so riêng tổng: giá hai dòng có thể đổi ngược chiều và tổng không đổi.
            for (var item : priced) {
                var line = item.line();
                var old = previous.remove(line.getProductId());
                if (old == null || !line.getSku().equals(old.getSku())
                        || line.getQuantity() != old.getQuantity()
                        || line.getUnitPriceVnd() != old.getUnitPriceVnd()) return false;
            }
            return previous.isEmpty();
        }
    }
}
