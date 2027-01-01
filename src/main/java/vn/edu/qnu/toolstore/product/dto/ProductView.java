package vn.edu.qnu.toolstore.product.dto;

import java.util.Map;
import vn.edu.qnu.toolstore.inventory.StockView;
import vn.edu.qnu.toolstore.product.ProductSnapshot;

public record ProductView(ProductSnapshot product, String toolType, String unit, String usage, String imagePath,
        String brand, String description, String dimension, Map<String, String> specifications,
        StockView stock) {
}
