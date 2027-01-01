package vn.edu.qnu.toolstore.product.domain;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.DiscriminatorValue;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.MapKeyColumn;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import org.javamoney.moneta.Money;
import org.salespointframework.catalog.Product;
import org.salespointframework.quantity.Metric;
import vn.edu.qnu.toolstore.product.ProductStatus;

@Entity
@DiscriminatorValue("TOOL_PRODUCT")
public class ToolProduct extends Product {

    @Column(unique = true, updatable = false)
    private String sku;

    private String toolType;

    private String unit;

    @Column(name = "usage_purpose")
    private String usage;

    private String imagePath;

    private String brand;

    @Column(length = 1000)
    private String description;

    private String dimension;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "tool_product_specification", joinColumns = @JoinColumn(name = "product_id"))
    @MapKeyColumn(name = "specification_name")
    @Column(name = "specification_value")
    private Map<String, String> specifications = new LinkedHashMap<>();

    @Enumerated(EnumType.STRING)
    @Column(name = "product_status", length = 16)
    private ProductStatus status;

    protected ToolProduct() {
    }

    public ToolProduct(String sku, String name, long initialPriceVnd, String toolType, String unit, String usage,
            String imagePath, String brand, String description, String dimension,
            Map<String, String> specifications, ProductStatus status) {
        super(requireNonBlank(name, "name"), Money.of(requirePositive(initialPriceVnd), "VND"), Metric.UNIT);
        this.sku = requireNonBlank(sku, "sku");
        this.toolType = requireNonBlank(toolType, "toolType");
        this.unit = requireNonBlank(unit, "unit");
        this.usage = requireNonBlank(usage, "usage");
        this.imagePath = requireNonBlank(imagePath, "imagePath");
        this.brand = brand;
        this.description = description;
        this.dimension = dimension;
        this.specifications = new LinkedHashMap<>(specifications == null ? Map.of() : specifications);
        this.status = Objects.requireNonNull(status, "status must not be null");
    }

    public String getSku() {
        return sku;
    }

    public String getToolType() {
        return toolType;
    }

    public String getUnit() {
        return unit;
    }

    public String getUsage() {
        return usage;
    }

    public String getImagePath() {
        return imagePath;
    }

    public String getBrand() {
        return brand;
    }

    public String getDescription() {
        return description;
    }

    public String getDimension() {
        return dimension;
    }

    public Map<String, String> getSpecifications() {
        return Collections.unmodifiableMap(new LinkedHashMap<>(specifications));
    }

    public ProductStatus getStatus() {
        return status;
    }

    public boolean isActive() {
        return ProductStatus.ACTIVE == status;
    }

    public long initialPriceVnd() {
        var price = getPrice();
        if (price == null || !"VND".equals(price.getCurrency().getCurrencyCode())) {
            throw new IllegalStateException("Product initial price is not in VND");
        }
        return price.getNumber().numberValueExact(java.math.BigDecimal.class).longValueExact();
    }

    public void updateInfo(String name, String toolType, String unit, String usage, String imagePath,
            String brand, String description, String dimension, Map<String, String> specifications) {
        setName(requireNonBlank(name, "name"));
        this.toolType = requireNonBlank(toolType, "toolType");
        this.unit = requireNonBlank(unit, "unit");
        this.usage = requireNonBlank(usage, "usage");
        if (imagePath != null && !imagePath.isBlank()) {
            this.imagePath = imagePath;
        }
        this.brand = brand;
        this.description = description;
        this.dimension = dimension;
        this.specifications.clear();
        if (specifications != null) {
            this.specifications.putAll(specifications);
        }
    }

    public void changeStatus(ProductStatus targetStatus) {
        this.status = Objects.requireNonNull(targetStatus, "targetStatus must not be null");
    }

    private static String requireNonBlank(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " must not be blank");
        }
        return value;
    }

    private static long requirePositive(long value) {
        if (value <= 0) {
            throw new IllegalArgumentException("initialPriceVnd must be positive");
        }
        return value;
    }
}
