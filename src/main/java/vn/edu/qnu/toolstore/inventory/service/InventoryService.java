package vn.edu.qnu.toolstore.inventory.service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.salespointframework.catalog.Product;
import org.salespointframework.catalog.Product.ProductIdentifier;
import org.salespointframework.inventory.UniqueInventory;
import org.salespointframework.inventory.UniqueInventoryItem;
import org.salespointframework.quantity.Quantity;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import vn.edu.qnu.toolstore.inventory.domain.InventoryMetadata;
import vn.edu.qnu.toolstore.inventory.repository.InventoryLockRepository;
import vn.edu.qnu.toolstore.inventory.repository.InventoryMetadataRepository;

/**
 * Transaction participants for PRD and SALE.
 * Callers own authorization and the preceding account/product locks.
 * User-facing inventory queries and threshold changes require ACC/PRD integration.
 */
@Service
public class InventoryService {

    private final UniqueInventory<UniqueInventoryItem> inventory;
    private final InventoryMetadataRepository metadata;
    private final InventoryLockRepository inventoryLocks;
    private final Clock clock;

    public InventoryService(UniqueInventory<UniqueInventoryItem> inventory,
            InventoryMetadataRepository metadata, InventoryLockRepository inventoryLocks,
            @Qualifier("toolStoreClock") Clock clock) {
        this.inventory = inventory;
        this.metadata = metadata;
        this.inventoryLocks = inventoryLocks;
        this.clock = clock;
    }

    /**
     * PRD has already persisted a new product in the same transaction.
     * Never reset existing stock or repair incomplete data silently.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void initializeStock(Product product) {
        Objects.requireNonNull(product, "product");
        var pid = Objects.requireNonNull(product.getId(), "product identifier");
        if (inventory.findByProductIdentifier(pid).isPresent() || metadata.existsById(pid)) {
            throw new IllegalStateException("Inventory already initialized or inconsistent: " + pid);
        }
        inventory.save(new UniqueInventoryItem(product, Quantity.of(0)));
        metadata.save(new InventoryMetadata(pid, LocalDateTime.now(clock)));
    }

    /**
     * SALE has already locked all products in the agreed identifier order.
     * Stock locks are held by the caller's transaction; no quantity is changed.
     * The caller supplies non-empty, distinct identifiers.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public Map<ProductIdentifier, Integer> lockForSale(List<ProductIdentifier> ids) {
        Map<ProductIdentifier, Integer> available = new LinkedHashMap<>();
        for (var item : inventoryLocks.lockByProductIds(ids)) {
            var pid = item.getProduct().getId();
            if (!metadata.existsById(pid)) {
                throw new IllegalStateException("Missing inventory metadata: " + pid);
            }
            available.put(pid, InventoryStockReader.checkedQuantity(item.getQuantity().getAmount()));
        }
        return Collections.unmodifiableMap(available);
    }

    /**
     * Called after the Salespoint OrderCompleted listener, in the same write
     * transaction and after all stock locks. Caller processes metadata in the
     * agreed product identifier order. This method never decrements stock.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void recordStockChange(ProductIdentifier pid) {
        Objects.requireNonNull(pid, "product identifier");
        var details = metadata.lockById(pid).orElseThrow(
                () -> new IllegalStateException("Missing inventory metadata: " + pid));
        details.markUpdated(LocalDateTime.now(clock));
    }
}
