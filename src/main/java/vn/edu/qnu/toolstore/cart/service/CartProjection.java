package vn.edu.qnu.toolstore.cart.service;

import java.util.ArrayList;
import java.util.List;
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

    // Giá hiển thị được CartService quyết định: giá hiện hành hoặc snapshot của OPEN hợp lệ.
    // Lỗi truy xuất PRD/INV phải được xử lý trước; không thay lỗi bằng số tồn 0.
    CartLineView inspectLine(CartLine line, String sku, String productName,
                             long displayPriceVnd, boolean selling, int availableQuantity) {
        Objects.requireNonNull(line);
        var issues = new ArrayList<CartLineView.Issue>();
        if (!selling) {
            issues.add(CartLineView.Issue.NOT_FOR_SALE);
        }
        if (availableQuantity == 0) {
            issues.add(CartLineView.Issue.OUT_OF_STOCK);
        } else if (availableQuantity < line.getQuantity()) {
            issues.add(CartLineView.Issue.INSUFFICIENT_STOCK);
        }
        return new CartLineView(line.getProductId(), sku, productName, line.getQuantity(),
                line.getLastSeenUnitPriceVnd(), displayPriceVnd, availableQuantity, issues);
    }

    long totalVnd(List<CartLineView> lines) {
        long total = 0;
        for (var line : lines) {
            total = Math.addExact(total, line.lineTotalVnd());
        }
        return total;
    }

    // Chỉ xét nội dung giỏ. CartService vẫn phải kiểm quyền, phiên và lượt thanh toán.
    boolean eligible(List<CartLineView> lines) {
        return !lines.isEmpty() && lines.stream().allMatch(line -> line.issues().isEmpty());
    }

    public long lineTotalVnd(long unitVnd, int quantity) {
        if (unitVnd <= 0 || quantity <= 0) {
            throw new IllegalArgumentException("Đơn giá và số lượng phải dương");
        }
        return Math.multiplyExact(unitVnd, quantity);
    }
}
