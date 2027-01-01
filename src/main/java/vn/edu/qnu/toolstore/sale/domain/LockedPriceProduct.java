package vn.edu.qnu.toolstore.sale.domain;

import org.javamoney.moneta.Money;
import org.salespointframework.catalog.Product;

/** Chỉ dùng làm đầu vào addOrderLine, tuyệt đối không lưu vào Catalog. */
final class LockedPriceProduct extends Product {
    private final ProductIdentifier originalId;

    LockedPriceProduct(CheckoutLine line, String name) {
        super(name, Money.of(line.getUnitPriceVnd(), "VND"));
        originalId = line.getProductId();
    }

    @Override public ProductIdentifier getId() { return originalId; }
}
