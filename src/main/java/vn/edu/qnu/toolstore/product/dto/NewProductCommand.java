package vn.edu.qnu.toolstore.product.dto;

import java.math.BigDecimal;
import java.util.Map;
import org.springframework.web.multipart.MultipartFile;
import vn.edu.qnu.toolstore.product.ProductStatus;

public record NewProductCommand(String sku, String name, String toolType, String unit, String usage,
        MultipartFile image, String brand, String description, String dimension,
        Map<String, String> specifications, ProductStatus status, BigDecimal initialPrice) {
}
