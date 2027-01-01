package vn.edu.qnu.toolstore.product.service;

import java.util.Map;

/** Field-specific validation errors safe to render in PRD forms. */
public final class ProductValidationException extends RuntimeException {

    private final Map<String, String> errors;

    public ProductValidationException(Map<String, String> errors) {
        super("Thông tin sản phẩm chưa hợp lệ.");
        this.errors = Map.copyOf(errors);
    }

    public Map<String, String> errors() {
        return errors;
    }
}
