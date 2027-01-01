package vn.edu.qnu.toolstore.inventory.service;

import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.NoSuchElementException;
import java.util.Objects;
import org.salespointframework.catalog.Product.ProductIdentifier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.edu.qnu.toolstore.account.AccountAccessService;
import vn.edu.qnu.toolstore.account.AccountRoles;
import vn.edu.qnu.toolstore.inventory.InventoryProductLookup;
import vn.edu.qnu.toolstore.inventory.InventoryProductLookup.ProductInfo;
import vn.edu.qnu.toolstore.inventory.InventoryStockAccess;
import vn.edu.qnu.toolstore.inventory.StockStatus;
import vn.edu.qnu.toolstore.inventory.StockView;

/**
 * Truy vấn tồn kho dành cho người dùng; kiểm quyền tại Service trước khi lấy dữ liệu.
 * Chỉ ghép thông tin Catalog và tồn Salespoint, không thay đổi số lượng hoặc metadata.
 */
@Service
@Transactional(readOnly = true)
public class InventoryQueryService {

    private static final int PAGE_SIZE = 10;
    private static final Comparator<StockRow> SKU_ORDER = Comparator
            .comparing((StockRow row) -> row.stock().sku())
            .thenComparing(row -> row.productId().toString());
    private static final Comparator<StockRow> ALERT_ORDER = Comparator
            .comparingInt((StockRow row) -> row.stock().status() == StockStatus.OUT_OF_STOCK ? 0 : 1)
            .thenComparing(SKU_ORDER);

    private final AccountAccessService access;
    private final InventoryProductLookup products;
    private final InventoryStockAccess stock;

    public InventoryQueryService(AccountAccessService access, InventoryProductLookup products,
            InventoryStockAccess stock) {
        this.access = access;
        this.products = products;
        this.stock = stock;
    }

    public StockView findStock(ProductIdentifier pid) {
        boolean manager = canManage();
        var product = products.findProduct(Objects.requireNonNull(pid))
                .filter(p -> manager || p.active())
                .orElseThrow(() -> new NoSuchElementException("Không tìm thấy sản phẩm trong phạm vi truy cập."));
        return readRow(product, manager).stock();
    }

    public List<StockView> listStock(String keyword) {
        boolean manager = canManage();
        return visibleProducts(manager).stream()
                .filter(product -> matches(product.sku(), product.name(), keyword))
                .map(product -> readRow(product, manager))
                .sorted(SKU_ORDER)
                .map(StockRow::stock)
                .toList();
    }

    public List<StockView> listAlerts() {
        access.requireRole(AccountRoles.MANAGER);
        return visibleProducts(true).stream()
                .filter(ProductInfo::active)
                .map(product -> readRow(product, true))
                .filter(InventoryQueryService::isAlert)
                .sorted(ALERT_ORDER)
                .map(StockRow::stock)
                .toList();
    }

    /**
     * Lọc quyền trước khi đọc tồn, sau đó tính cảnh báo, tìm kiếm và phân trang.
     * Lỗi đọc được truyền về Controller, không trả danh sách hoặc số đếm giả.
     */
    public InventoryPage page(String keyword, boolean alerts, int requestedPage) {
        boolean manager;
        if (alerts) {
            access.requireRole(AccountRoles.MANAGER);
            manager = true;
        } else {
            manager = canManage();
        }
        if (requestedPage < 1) {
            throw new IllegalArgumentException("Page must be positive");
        }

        var visible = visibleProducts(manager);
        var rows = visible.stream()
                .filter(product -> !alerts || product.active())
                .map(product -> readRow(product, manager))
                .toList();
        Integer alertCount = manager ? Math.toIntExact(rows.stream().filter(InventoryQueryService::isAlert).count()) : null;
        var filtered = rows.stream()
                .filter(row -> !alerts || isAlert(row))
                .filter(row -> matches(row.stock().sku(), row.stock().name(), keyword))
                .sorted(alerts ? ALERT_ORDER : SKU_ORDER)
                .toList();

        int totalPages = Math.max(1, (int) ((filtered.size() + (long) PAGE_SIZE - 1) / PAGE_SIZE));
        int current = Math.min(requestedPage, totalPages);
        int start = (current - 1) * PAGE_SIZE;
        int end = (int) Math.min(start + (long) PAGE_SIZE, filtered.size());
        return new InventoryPage(filtered.subList(start, end), visible.size(), alertCount,
                current, totalPages);
    }

    private boolean canManage() {
        var account = access.requireRole(AccountRoles.MANAGER, AccountRoles.STAFF);
        return AccountRoles.allows(account.role(), AccountRoles.MANAGER);
    }

    private List<ProductInfo> visibleProducts(boolean manager) {
        return products.listProducts().stream()
                .filter(product -> product.active() || manager)
                .toList();
    }

    private StockRow readRow(ProductInfo product, boolean manager) {
        var view = stock.readStock(product.id(), product.sku(), product.name(), manager);
        String thresholdUrl = manager && product.active()
                ? "/inventory/" + product.id() + "/threshold" : null;
        return new StockRow(product.id(), view, product.active(), thresholdUrl);
    }

    private static boolean isAlert(StockRow row) {
        return row.active() && row.stock().status() != StockStatus.NORMAL;
    }

    private static boolean matches(String sku, String name, String keyword) {
        if (keyword == null || keyword.isBlank()) {
            return true;
        }
        var text = keyword.strip().toLowerCase(Locale.ROOT);
        return sku.toLowerCase(Locale.ROOT).contains(text)
                || name.toLowerCase(Locale.ROOT).contains(text);
    }

    /** Dữ liệu mỗi dòng; chỉ cung cấp URL đổi ngưỡng cho vai trò quản lý và sản phẩm đang kinh doanh. */
    public record StockRow(ProductIdentifier productId, StockView stock, boolean active, String thresholdUrl) {
    }

    public record InventoryPage(List<StockRow> rows, int allCount, Integer alertCount, int current, int total) {
        public InventoryPage {
            rows = List.copyOf(rows);
        }
    }
}
