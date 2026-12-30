package vn.edu.qnu.toolstoremapping;

import org.javamoney.moneta.Money;
import org.salespointframework.catalog.Product;

// Not an entity: only supplies the historical identity, name and price to native OrderLine.
public class MappingLockedPriceProduct extends Product {

    private final ProductIdentifier originalId;

    public MappingLockedPriceProduct(ProductIdentifier originalId, String name, long priceVnd) {
        super(name, Money.of(priceVnd, "VND"));
        this.originalId = originalId;
    }

    @Override
    public ProductIdentifier getId() {
        return originalId;
    }
}
