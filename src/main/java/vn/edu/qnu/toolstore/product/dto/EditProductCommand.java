package vn.edu.qnu.toolstore.product.dto;

import java.util.Map;
import org.springframework.web.multipart.MultipartFile;

public record EditProductCommand(String name, String toolType, String unit, String usage, MultipartFile image,
        String brand, String description, String dimension, Map<String, String> specifications) {
}
