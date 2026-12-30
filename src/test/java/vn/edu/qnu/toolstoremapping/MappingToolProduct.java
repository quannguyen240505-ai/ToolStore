package vn.edu.qnu.toolstoremapping;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.DiscriminatorValue;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.MapKeyColumn;
import java.util.HashMap;
import java.util.Map;
import org.javamoney.moneta.Money;
import org.salespointframework.catalog.Product;

@Entity
@DiscriminatorValue("M03_TOOL_PRODUCT")
public class MappingToolProduct extends Product {

    @Column(unique = true, updatable = false)
    private String sku;
    private String toolType;
    private String unit;
    private String usage;
    private String imagePath;
    private String status;

    @ElementCollection
    @CollectionTable(name = "m03_tool_specification", joinColumns = @JoinColumn(name = "product_id"))
    @MapKeyColumn(name = "specification_name")
    @Column(name = "specification_value")
    private Map<String, String> specifications = new HashMap<>();

    protected MappingToolProduct() {
    }

    public MappingToolProduct(String sku, String name, long priceVnd) {
        super(name, Money.of(priceVnd, "VND"));
        this.sku = sku;
        this.toolType = "HAND_TOOL";
        this.unit = "Cái";
        this.usage = "Fixture";
        this.imagePath = "fixture.png";
        this.status = "ACTIVE";
        specifications.put("size", "8 inch");
    }

    public String getSku() {
        return sku;
    }

    public Map<String, String> getSpecifications() {
        return Map.copyOf(specifications);
    }
}
