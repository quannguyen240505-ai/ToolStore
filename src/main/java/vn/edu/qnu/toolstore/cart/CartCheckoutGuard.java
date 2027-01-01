package vn.edu.qnu.toolstore.cart;

import java.util.Map;
import java.util.UUID;
import org.salespointframework.catalog.Product.ProductIdentifier;

/**
 * CART cần biết lượt active dưới khóa giỏ, không phụ thuộc repository nội bộ SALE.
 * SALE thực hiện giao kèo này, tránh phụ thuộc vòng giữa hai module.
 */
public interface CartCheckoutGuard {

    Active active(UUID cartId, String sessionId);

    record Active(boolean open, boolean processing, Map<ProductIdentifier, Long> heldPrices) {
        public Active {
            heldPrices = Map.copyOf(heldPrices);
        }
        public boolean frozen() { return open || processing; }
    }
}
