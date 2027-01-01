package vn.edu.qnu.toolstore.product.dto;

import java.util.Map;
import vn.edu.qnu.toolstore.product.ProductStatus;

public record ProductFilter(String keyword, String toolType, String usage, String dimension,
        Map<String, String> specifications, ProductStatus status) {

    public ProductFilter {
        specifications = specifications == null ? Map.of() : Map.copyOf(specifications);
    }

    public ProductFilter(String keyword, String toolType, String usage, String dimension,
            Map<String, String> specifications) {
        this(keyword, toolType, usage, dimension, specifications, null);
    }

    public static ProductFilter empty() {
        return new ProductFilter(null, null, null, null, Map.of(), null);
    }
}
