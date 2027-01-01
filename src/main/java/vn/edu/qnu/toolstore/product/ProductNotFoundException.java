package vn.edu.qnu.toolstore.product;

import org.salespointframework.catalog.Product.ProductIdentifier;

public final class ProductNotFoundException extends RuntimeException {

    public ProductNotFoundException(ProductIdentifier productId) {
        super("Không tìm thấy sản phẩm: " + productId);
    }

    public ProductNotFoundException(String message) {
        super(message);
    }
}
