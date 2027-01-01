package vn.edu.qnu.toolstore.inventory.service;

import java.math.BigDecimal;
import java.util.Objects;
import org.salespointframework.catalog.Product.ProductIdentifier;
import org.salespointframework.inventory.UniqueInventory;
import org.salespointframework.inventory.UniqueInventoryItem;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import vn.edu.qnu.toolstore.inventory.StockView;
import vn.edu.qnu.toolstore.inventory.repository.InventoryMetadataRepository;

/** Hỗ trợ truy vấn nội bộ. Bên gọi phải kiểm tra quyền và xác định sản phẩm trong Catalog. */
@Component
class InventoryStockReader {
    private final UniqueInventory<UniqueInventoryItem> inventory;
    private final InventoryMetadataRepository metadata;

    InventoryStockReader(UniqueInventory<UniqueInventoryItem> inventory,
            InventoryMetadataRepository metadata) {
        this.inventory = inventory;
        this.metadata = metadata;
    }

    @Transactional(readOnly = true)
    public StockView read(ProductIdentifier pid, String sku, String name,
            boolean includeMetadata) {
        var stock = requireQuantity(pid);
        var details = metadata.findById(pid).orElseThrow(
                () -> new IllegalStateException("Missing inventory metadata: " + pid));
        return StockViewMapper.map(sku, name, stock, details, includeMetadata);
    }

    @Transactional(readOnly = true)
    public boolean hasStock(ProductIdentifier pid, int requested) {
        if (requested <= 0) throw new IllegalArgumentException("Requested quantity must be positive");
        int available = requireQuantity(pid);
        if (!metadata.existsById(pid)) {
            throw new IllegalStateException("Missing inventory metadata: " + pid);
        }
        return available >= requested;
    }

    private int requireQuantity(ProductIdentifier pid) {
        Objects.requireNonNull(pid, "product identifier");
        var item = inventory.findByProductIdentifier(pid).orElseThrow(
                () -> new IllegalStateException("Missing inventory item: " + pid));
        return checkedQuantity(item.getQuantity().getAmount());
    }

    static int checkedQuantity(BigDecimal amount) {
        final int value;
        try {
            value = amount.intValueExact();
        } catch (ArithmeticException ex) {
            throw new IllegalStateException("Invalid inventory quantity", ex);
        }
        if (value < 0) throw new IllegalStateException("Negative inventory quantity");
        return value;
    }
}
