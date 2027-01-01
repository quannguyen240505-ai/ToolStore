package vn.edu.qnu.toolstore.inventory.service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.dao.DataRetrievalFailureException;
import vn.edu.qnu.toolstore.account.AccountAccessService;
import vn.edu.qnu.toolstore.account.AccountRoles;
import vn.edu.qnu.toolstore.inventory.InventoryProductLookup;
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
 * Cung cấp các thao tác tham gia Transaction và truy vấn tồn kho nội bộ cho PRD, CART và SALE.
 * Bên gọi chịu trách nhiệm kiểm tra quyền và khóa tài khoản/sản phẩm trước đó.
 * Truy vấn tồn kho cho người dùng được điều phối bởi InventoryQueryService.
 */
@Service
@Proxyable(ProxyType.TARGET_CLASS)
public class InventoryService implements InventoryStockAccess {

    private final UniqueInventory<UniqueInventoryItem> inventory;
    private final InventoryMetadataRepository metadata;
    private final InventoryLockRepository inventoryLocks;
    private final Clock clock;
    private final InventoryStockReader stockReader;
    private final AccountAccessService access;
    private final InventoryProductLookup products;

    public InventoryService(UniqueInventory<UniqueInventoryItem> inventory,
            InventoryMetadataRepository metadata, InventoryLockRepository inventoryLocks,
            @Qualifier("toolStoreClock") Clock clock, InventoryStockReader stockReader,
            AccountAccessService access, InventoryProductLookup products) {
        this.inventory = inventory;
        this.metadata = metadata;
        this.inventoryLocks = inventoryLocks;
        this.clock = clock;
        this.stockReader = stockReader;
        this.access = access;
        this.products = products;
    }

    /**
     * PRD đã lưu sản phẩm mới trong cùng Transaction.
     * Không đặt lại tồn kho hiện có hoặc tự ý sửa dữ liệu không đầy đủ.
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
     * SALE đã khóa toàn bộ sản phẩm theo thứ tự định danh đã thống nhất.
     * Transaction của bên gọi giữ các khóa tồn kho; phương thức không thay đổi số lượng.
     * Danh sách định danh do bên gọi cung cấp phải khác rỗng và không trùng lặp.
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

    /** Đọc tồn kho cho bên gọi đã kiểm tra quyền xem sản phẩm và vai trò. */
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
     * Truy vấn nội bộ về khả năng đáp ứng số lượng. Bên gọi kiểm tra trạng thái sản phẩm và quyền.
     * SALE phải kiểm tra lại số lượng tồn dưới khóa trước khi ghi nhận giao dịch bán hàng.
     */
    @Transactional(readOnly = true)
    @Override
    public boolean hasStock(ProductIdentifier pid, int quantity) {
        return stockReader.hasStock(pid, quantity);
    }

    /**
     * UC-INV-04: chỉ OWNER/MANAGER được đổi ngưỡng của sản phẩm đang kinh doanh.
     * Thứ tự khóa: ACC -> PRD -> inventory item -> metadata.
     * Không thay đổi số lượng tồn, phiếu nhập hoặc đơn hàng.
     */
    @Transactional
    public void changeThreshold(ProductIdentifier pid, int value) {
        var actor = access.requireRole(AccountRoles.MANAGER);
        if (value < 0) {
            throw new InventoryThresholdException(InventoryThresholdException.Reason.INVALID_VALUE);
        }
        if (pid == null) {
            throw new InventoryThresholdException(InventoryThresholdException.Reason.NOT_FOUND);
        }
        access.recheckForWrite(actor);
        var product = products.lockProduct(pid).orElseThrow(
                () -> new InventoryThresholdException(InventoryThresholdException.Reason.NOT_FOUND));
        if (!product.active()) {
            throw new InventoryThresholdException(InventoryThresholdException.Reason.INACTIVE);
        }

        var item = inventoryLocks.lockByProductIds(List.of(pid)).getFirst();
        try {
            InventoryStockReader.checkedQuantity(item.getQuantity().getAmount());
        } catch (IllegalStateException ex) {
            throw new DataRetrievalFailureException("Dữ liệu số lượng tồn không hợp lệ.", ex);
        }
        var details = metadata.lockById(pid).orElseThrow(
                () -> new DataRetrievalFailureException("Thiếu metadata tồn kho."));
        details.changeThreshold(value);
        details.markUpdated(LocalDateTime.now(clock));
    }

    /**
     * Luồng xác nhận phiếu nhập đã khóa tài khoản, phiếu nhập và toàn bộ sản phẩm.
     * Khóa tất cả inventory item trước, sau đó khóa từng bản ghi metadata theo cùng thứ tự.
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
     * Chỉ gọi sau lockForReceipt trong cùng Transaction xác nhận phiếu nhập.
     * Bên gọi chịu trách nhiệm khóa tài khoản, phiếu nhập và sản phẩm trước đó.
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
     * Gọi sau listener OrderCompleted của Salespoint, trong cùng Transaction ghi
     * và sau khi đã khóa toàn bộ tồn kho. Bên gọi xử lý metadata theo thứ tự
     * định danh sản phẩm đã thống nhất. Phương thức này không trừ tồn kho.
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
