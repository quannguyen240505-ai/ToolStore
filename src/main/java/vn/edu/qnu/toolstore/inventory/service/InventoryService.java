package vn.edu.qnu.toolstore.inventory.service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.dao.DataRetrievalFailureException;
import vn.edu.qnu.toolstore.inventory.InventoryStockAccess;
import vn.edu.qnu.toolstore.inventory.StockView;

import org.salespointframework.catalog.Product.ProductIdentifier;
import org.salespointframework.catalog.Product;
import org.salespointframework.inventory.UniqueInventory;
import org.salespointframework.inventory.UniqueInventoryItem;
import org.salespointframework.quantity.Quantity;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.context.annotation.Proxyable;
import org.springframework.context.annotation.ProxyType;

import vn.edu.qnu.toolstore.inventory.domain.InventoryMetadata;
import vn.edu.qnu.toolstore.inventory.domain.StockChange;
import vn.edu.qnu.toolstore.inventory.repository.InventoryLockRepository;
import vn.edu.qnu.toolstore.inventory.repository.InventoryMetadataRepository;

/**
 * Transaction participants and internal stock queries for PRD, CART and SALE.
 * Callers own authorization and the preceding account/product locks.
 * User-facing inventory queries and threshold changes require ACC/PRD integration.
 */
@Service
@Proxyable(ProxyType.TARGET_CLASS)
public class InventoryService implements InventoryStockAccess {

    private final UniqueInventory<UniqueInventoryItem> inventory;
    private final InventoryMetadataRepository metadata;
    private final InventoryLockRepository inventoryLocks;
    private final Clock clock;
    private final InventoryStockReader stockReader;

    public InventoryService(UniqueInventory<UniqueInventoryItem> inventory,
            InventoryMetadataRepository metadata, InventoryLockRepository inventoryLocks,
            @Qualifier("toolStoreClock") Clock clock, InventoryStockReader stockReader) {
        this.inventory = inventory;
        this.metadata = metadata;
        this.inventoryLocks = inventoryLocks;
        this.clock = clock;
        this.stockReader = stockReader;
    }

    /**
     * PRD has already persisted a new product in the same transaction.
     * Never reset existing stock or repair incomplete data silently.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    @Override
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
    @Override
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

    /** Read stock for a caller that has already checked product visibility and role. */
    @Override
    @Transactional(readOnly = true)
    public StockView readStock(ProductIdentifier pid, String sku, String name, boolean includeMetadata) {
        try {
            return stockReader.read(pid, sku, name, includeMetadata);
        } catch (IllegalStateException ex) {
            throw new DataRetrievalFailureException("Không thể truy xuất dữ liệu tồn kho.", ex);
        }
    }

    /**
     * Internal availability query. The caller checks product status and authorization.
     * SALE must recheck the stock under lock before recording a sale.
     */
    @Transactional(readOnly = true)
    @Override
    public boolean hasStock(ProductIdentifier pid, int quantity) {
        return stockReader.hasStock(pid, quantity);
    }

    /**
     * Receipt confirmation has locked the account, receipt and all products.
     * Lock every inventory item first, then every metadata row in the same order.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    void lockForReceipt(List<ProductIdentifier> ids) {
        var available = lockForSale(ids);
        for (var pid : available.keySet()) {
            metadata.lockById(pid).orElseThrow(
                    () -> new IllegalStateException("Missing inventory metadata: " + pid));
        }
    }

    /**
     * Called only after lockForReceipt in the same confirmation transaction.
     * The caller is responsible for the preceding account, receipt and product locks.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    StockChange receive(ProductIdentifier pid, int quantity) {
        Objects.requireNonNull(pid, "product identifier");
        if (quantity <= 0) {
            throw new IllegalArgumentException("Received quantity must be positive");
        }
        var item = inventory.findByProductIdentifier(pid).orElseThrow(
                () -> new IllegalStateException("Missing inventory item: " + pid));
        var details = metadata.findById(pid).orElseThrow(
                () -> new IllegalStateException("Missing inventory metadata: " + pid));

        int before = InventoryStockReader.checkedQuantity(item.getQuantity().getAmount());
        int after = Math.addExact(before, quantity);
        inventory.save(item.increaseQuantity(Quantity.of(quantity)));
        details.markUpdated(LocalDateTime.now(clock));
        return new StockChange(before, after);
    }

    /**
     * Called after the Salespoint OrderCompleted listener, in the same write
     * transaction and after all stock locks. Caller processes metadata in the
     * agreed product identifier order. This method never decrements stock.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    @Override
    public void recordStockChange(ProductIdentifier pid) {
        Objects.requireNonNull(pid, "product identifier");
        var details = metadata.lockById(pid).orElseThrow(
                () -> new IllegalStateException("Missing inventory metadata: " + pid));
        details.markUpdated(LocalDateTime.now(clock));
    }
}
