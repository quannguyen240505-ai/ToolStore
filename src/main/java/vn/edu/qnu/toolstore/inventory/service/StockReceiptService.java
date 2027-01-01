package vn.edu.qnu.toolstore.inventory.service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.UUID;
import org.salespointframework.catalog.Product.ProductIdentifier;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.dao.DataRetrievalFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.edu.qnu.toolstore.account.AccountAccessService;
import vn.edu.qnu.toolstore.account.AccountRoles;
import vn.edu.qnu.toolstore.inventory.InventoryProductLookup;
import vn.edu.qnu.toolstore.inventory.InventoryProductLookup.ProductInfo;
import vn.edu.qnu.toolstore.inventory.domain.ReceiptState;
import vn.edu.qnu.toolstore.inventory.domain.StockReceipt;
import vn.edu.qnu.toolstore.inventory.domain.StockReceiptLine;
import vn.edu.qnu.toolstore.inventory.repository.StockReceiptRepository;

/** UC-INV-02/03: thao tác phiếu nháp, xác nhận nguyên tử và tra cứu chỉ đọc. */
@Service
public class StockReceiptService {

    private final StockReceiptRepository receipts;
    private final AccountAccessService access;
    private final InventoryProductLookup products;
    private final InventoryService inventory;
    private final Clock clock;

    public StockReceiptService(StockReceiptRepository receipts, AccountAccessService access,
            InventoryProductLookup products, InventoryService inventory,
            @Qualifier("toolStoreClock") Clock clock) {
        this.receipts = receipts;
        this.access = access;
        this.products = products;
        this.inventory = inventory;
        this.clock = clock;
    }

    @Transactional
    public StockReceipt createDraft() {
        var actor = access.requireRole(AccountRoles.MANAGER);
        access.recheckForWrite(actor);
        var receipt = new StockReceipt(actor.id());
        receipt.recordActor(actor.id(), actor.fullName());
        return receipts.save(receipt);
    }

    @Transactional
    public void addLine(UUID id, ProductIdentifier pid, int qty) {
        var receipt = lockDraft(id);
        requirePositive(qty);
        requireActive(pid);
        try {
            receipt.addLine(pid, qty);
        } catch (ArithmeticException ex) {
            throw new ReceiptException("Tổng số lượng của sản phẩm vượt giới hạn.");
        }
    }

    @Transactional
    public void updateLine(UUID id, ProductIdentifier pid, int qty) {
        var receipt = lockDraft(id);
        requirePositive(qty);
        requireActive(pid);
        requireLine(receipt, pid);
        receipt.updateLine(pid, qty);
    }

    @Transactional
    public void removeLine(UUID id, ProductIdentifier pid) {
        var receipt = lockDraft(id);
        requireLine(receipt, pid);
        receipt.removeLine(pid);
    }

    @Transactional
    public void changeNote(UUID id, String note) {
        var receipt = lockDraft(id);
        if (note != null && note.length() > 255) {
            throw new ReceiptException("Ghi chú tối đa 255 ký tự.");
        }
        receipt.changeNote(note == null ? null : note.strip());
    }

    @Transactional
    public void cancel(UUID id) {
        receipts.delete(lockDraft(id));
    }

    /**
     * ACC -> Receipt -> tất cả PRD -> tất cả tồn -> metadata.
     * Không mở Transaction độc lập; lỗi bất kỳ dòng nào phải rollback toàn bộ.
     */
    @Transactional
    public StockReceipt confirm(UUID id) {
        var actor = access.requireRole(AccountRoles.MANAGER);
        // Phiếu hoàn tất chỉ cần quyền đọc; không đánh giá lại trạng thái sản phẩm.
        var initial = receipts.findById(id).orElseThrow(ReceiptException::notFound);
        if (initial.getState() == ReceiptState.COMPLETED) return initialized(initial);
        access.recheckForWrite(actor);
        var receipt = lock(id);
        if (receipt.getState() == ReceiptState.COMPLETED) return initialized(receipt);

        var lines = receipt.getLines();
        if (lines.isEmpty()) throw new ReceiptException("Phiếu nhập cần ít nhất một sản phẩm.");
        var ids = new HashSet<ProductIdentifier>();
        for (var line : lines) {
            requirePositive(line.getQuantity());
            if (!ids.add(line.getProductId())) throw new ReceiptException("Phiếu có dòng trùng sản phẩm.");
        }
        var sorted = ids.stream().sorted(Comparator.comparing(ProductIdentifier::toString)).toList();
        var lockedProducts = new LinkedHashMap<ProductIdentifier, ProductInfo>();
        for (var pid : sorted) lockedProducts.put(pid, requireActive(pid));
        try {
            inventory.lockForReceipt(sorted);
            for (var pid : sorted) {
                var line = requireLine(receipt, pid);
                var product = lockedProducts.get(pid);
                receipt.recordProduct(pid, product.sku(), product.name());
                try {
                    receipt.recordStock(pid, inventory.receive(pid, line.getQuantity()));
                } catch (ArithmeticException ex) {
                    throw new ReceiptException("Số lượng tồn sau nhập của " + product.sku() + " vượt giới hạn.");
                }
            }
        } catch (IllegalStateException ex) {
            throw new DataRetrievalFailureException("Dữ liệu tồn kho không nhất quán.", ex);
        }
        receipt.recordActor(actor.id(), actor.fullName());
        // UUID của phiếu có ràng buộc duy nhất; cùng id không sinh mã mới khi xác nhận lại.
        receipt.complete("PN-" + id.toString().toUpperCase(java.util.Locale.ROOT), LocalDateTime.now(clock));
        return receipt;
    }

    @Transactional(readOnly = true)
    public StockReceipt getReceipt(UUID id) {
        access.requireRole(AccountRoles.MANAGER);
        return initialized(receipts.findById(id).orElseThrow(ReceiptException::notFound));
    }

    @Transactional(readOnly = true)
    public List<StockReceipt> findCompleted(ProductIdentifier pid) {
        access.requireRole(AccountRoles.MANAGER);
        return receipts.findByState(ReceiptState.COMPLETED).stream()
                .map(StockReceiptService::initialized)
                .filter(r -> pid == null || r.getLines().stream().anyMatch(l -> pid.equals(l.getProductId())))
                .sorted(Comparator.comparing(StockReceipt::getReceivedAt).reversed()
                        .thenComparing(StockReceipt::getId))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<StockReceipt> findDrafts() {
        access.requireRole(AccountRoles.MANAGER);
        return receipts.findByState(ReceiptState.DRAFT).stream()
                .map(StockReceiptService::initialized).sorted(Comparator.comparing(StockReceipt::getId)).toList();
    }

    @Transactional(readOnly = true)
    public List<ProductInfo> listProducts() {
        access.requireRole(AccountRoles.MANAGER);
        return products.listProducts().stream().sorted(Comparator.comparing(ProductInfo::sku)).toList();
    }

    private StockReceipt lockDraft(UUID id) {
        var actor = access.requireRole(AccountRoles.MANAGER);
        access.recheckForWrite(actor);
        var receipt = lock(id);
        if (receipt.getState() != ReceiptState.DRAFT) throw new ReceiptException("Phiếu đã hoàn tất, không thể sửa hoặc xóa.");
        return receipt;
    }

    private StockReceipt lock(UUID id) {
        return receipts.lockById(id).orElseThrow(ReceiptException::notFound);
    }

    private static StockReceipt initialized(StockReceipt receipt) {
        receipt.getLines(); // Khởi tạo ElementCollection trước khi kết thúc Transaction đọc.
        return receipt;
    }

    private ProductInfo requireActive(ProductIdentifier pid) {
        var product = products.lockProduct(pid).orElseThrow(() -> new ReceiptException("Không tìm thấy sản phẩm."));
        if (!product.active()) throw new ReceiptException("Sản phẩm " + product.sku() + " đã ngừng kinh doanh.");
        return product;
    }

    private static void requirePositive(int qty) {
        if (qty <= 0) throw new ReceiptException("Số lượng nhập phải là số nguyên dương.");
    }

    private static StockReceiptLine requireLine(StockReceipt receipt, ProductIdentifier pid) {
        return receipt.getLines().stream().filter(l -> l.getProductId().equals(pid)).findFirst()
                .orElseThrow(() -> new ReceiptException("Không tìm thấy dòng sản phẩm trong phiếu."));
    }
}
