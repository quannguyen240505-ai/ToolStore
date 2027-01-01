package vn.edu.qnu.toolstore.product.service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Objects;
import org.salespointframework.catalog.Product;
import org.salespointframework.catalog.Product.ProductIdentifier;
import org.salespointframework.inventory.UniqueInventory;
import org.salespointframework.inventory.UniqueInventoryItem;
import org.salespointframework.quantity.Quantity;
import org.springframework.dao.DataRetrievalFailureException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import vn.edu.qnu.toolstore.inventory.domain.InventoryMetadata;
import vn.edu.qnu.toolstore.inventory.repository.InventoryMetadataRepository;
import vn.edu.qnu.toolstore.product.dto.ProductStockView;

@Component
class SalespointProductStockGateway implements ProductStockGateway {

    private final UniqueInventory<UniqueInventoryItem> inventory;
    private final InventoryMetadataRepository metadata;
    private final Clock clock;

    SalespointProductStockGateway(UniqueInventory<UniqueInventoryItem> inventory,
            InventoryMetadataRepository metadata, Clock clock) {
        this.inventory = inventory;
        this.metadata = metadata;
        this.clock = clock;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void initializeStock(Product product) {
        Objects.requireNonNull(product, "product must not be null");
        var id = Objects.requireNonNull(product.getId(), "product id must not be null");
        if (inventory.findByProductIdentifier(id).isEmpty()) {
            inventory.save(new UniqueInventoryItem(product, Quantity.of(0)));
        }
        if (metadata.findById(id).isEmpty()) {
            metadata.save(new InventoryMetadata(id, LocalDateTime.now(clock)));
        }
    }

    @Override
    @Transactional(readOnly = true)
    public ProductStockView findStock(ProductIdentifier productId, boolean includeThreshold) {
        var item = inventory.findByProductIdentifier(productId)
                .orElseThrow(() -> new DataRetrievalFailureException("Không tìm thấy tồn kho cho sản phẩm: " + productId));
        var info = metadata.findById(productId)
                .orElseThrow(() -> new DataRetrievalFailureException("Không tìm thấy metadata tồn kho cho sản phẩm: " + productId));
        int quantity = item.getQuantity().getAmount().intValueExact();
        var status = info.assess(quantity);
        if (includeThreshold) {
            return new ProductStockView(quantity, status, info.getThreshold(), info.getUpdatedAt());
        }
        return new ProductStockView(quantity, status, null, null);
    }
}
