package vn.edu.qnu.toolstore.cart.service;

import java.util.Objects;
import org.salespointframework.catalog.Product;
import org.salespointframework.order.Cart;
import vn.edu.qnu.toolstore.cart.domain.CartLine;

public class CartProjection {

    // Cart của Salespoint chỉ tồn tại trong bộ nhớ để áp dụng delta.
    // Không dùng giá của Product/CartItem để tính tiền bán hiện hành.
    public int targetQuantity(CartLine line, Product product, int target) {
        Objects.requireNonNull(product);
        if (target <= 0) {
            throw new IllegalArgumentException("Số lượng phải là số nguyên dương");
        }
        if (line != null && !line.getProductId().equals(product.getId())) {
            throw new IllegalArgumentException("Sản phẩm không khớp dòng giỏ");
        }
        var cart = new Cart();
        int old = line == null ? 0 : line.getQuantity();
        if (old > 0) {
            cart.addOrUpdateItem(product, (long) old);
        }
        cart.addOrUpdateItem(product, (long) target - old);
        return cart.getQuantity(product).getAmount().intValueExact();
    }

    public long lineTotalVnd(long unitVnd, int quantity) {
        if (unitVnd <= 0 || quantity <= 0) {
            throw new IllegalArgumentException("Đơn giá và số lượng phải dương");
        }
        return Math.multiplyExact(unitVnd, quantity);
    }
}
