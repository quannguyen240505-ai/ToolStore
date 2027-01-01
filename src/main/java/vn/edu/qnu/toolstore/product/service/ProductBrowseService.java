package vn.edu.qnu.toolstore.product.service;

import java.time.Clock;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.salespointframework.catalog.Product.ProductIdentifier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.edu.qnu.toolstore.account.AccountAccessService;
import vn.edu.qnu.toolstore.account.AccountRoles;
import vn.edu.qnu.toolstore.inventory.InventoryStockAccess;
import vn.edu.qnu.toolstore.product.ProductCatalogService;
import vn.edu.qnu.toolstore.product.ProductNotFoundException;
import vn.edu.qnu.toolstore.product.ProductStatus;
import vn.edu.qnu.toolstore.product.domain.ToolProduct;
import vn.edu.qnu.toolstore.product.dto.ProductFilter;
import vn.edu.qnu.toolstore.product.dto.ProductView;
import vn.edu.qnu.toolstore.product.repository.ToolProductCatalog;

@Service
public class ProductBrowseService {

    private final ToolProductCatalog catalog;
    private final ProductCatalogService products;
    private final InventoryStockAccess stock;
    private final ProductImageStorage images;
    private final AccountAccessService access;
    private final Clock clock;

    ProductBrowseService(ToolProductCatalog catalog, ProductCatalogService products, InventoryStockAccess stock,
            ProductImageStorage images, AccountAccessService access, Clock clock) {
        this.catalog = catalog;
        this.products = products;
        this.stock = stock;
        this.images = images;
        this.access = access;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<ProductView> search(ProductFilter rawFilter) {
        var account = access.requireCurrentAccount();
        boolean manager = AccountRoles.allows(account.role(), AccountRoles.MANAGER);
        var filter = rawFilter == null ? ProductFilter.empty() : rawFilter;
        Instant asOf = Instant.now(clock);

        return catalog.findAll().stream()
                .filter(product -> manager || product.isActive())
                .filter(product -> !manager || filter.status() == null || product.getStatus() == filter.status())
                .filter(product -> matchesFilter(product, filter))
                .sorted(Comparator.comparing(ToolProduct::getSku))
                .map(product -> toView(product, asOf, manager))
                .toList();
    }

    @Transactional(readOnly = true)
    public ProductView getDetail(ProductIdentifier pid) {
        var account = access.requireCurrentAccount();
        boolean manager = AccountRoles.allows(account.role(), AccountRoles.MANAGER);
        var product = findVisibleProduct(pid, manager);
        return toView(product, Instant.now(clock), manager);
    }

    @Transactional(readOnly = true)
    public ProductImageStorage.StoredImage loadImage(ProductIdentifier pid) {
        var account = access.requireCurrentAccount();
        boolean manager = AccountRoles.allows(account.role(), AccountRoles.MANAGER);
        var product = findVisibleProduct(pid, manager);
        return images.resolve(product.getImagePath());
    }

    private ToolProduct findVisibleProduct(ProductIdentifier pid, boolean manager) {
        if (pid == null) {
            throw new ProductNotFoundException("Không tìm thấy sản phẩm.");
        }
        var product = catalog.findById(pid).orElseThrow(() -> new ProductNotFoundException(pid));
        if (!manager && !product.isActive()) {
            // Do not leak inactive products to STAFF.
            throw new ProductNotFoundException(pid);
        }
        return product;
    }

    private ProductView toView(ToolProduct product, Instant asOf, boolean includeThreshold) {
        var snapshot = products.getSaleProduct(product.getId(), asOf);
        var stockView = stock.readStock(product.getId(), product.getSku(), product.getName(), includeThreshold);
        return new ProductView(snapshot, product.getToolType(), product.getUnit(), product.getUsage(),
                product.getImagePath(), product.getBrand(), product.getDescription(), product.getDimension(),
                product.getSpecifications(), stockView);
    }

    static boolean matchesFilter(ToolProduct product, ProductFilter filter) {
        var keyword = normalize(filter.keyword());
        if (keyword != null && !containsIgnoreCase(product.getName(), keyword)
                && !containsIgnoreCase(product.getSku(), keyword)) {
            return false;
        }
        var toolType = normalize(filter.toolType());
        if (toolType != null && !containsIgnoreCase(product.getToolType(), toolType)) {
            return false;
        }
        var usage = normalize(filter.usage());
        if (usage != null && !containsIgnoreCase(product.getUsage(), usage)) {
            return false;
        }
        var dimension = normalize(filter.dimension());
        if (dimension != null && !containsIgnoreCase(product.getDimension(), dimension)) {
            return false;
        }
        if (filter.specifications() != null && !filter.specifications().isEmpty()) {
            if (!matchesSpecifications(product.getSpecifications(), filter.specifications())) {
                return false;
            }
        }
        return true;
    }

    private static boolean matchesSpecifications(Map<String, String> actual, Map<String, String> criteria) {
        for (var entry : criteria.entrySet()) {
            String key = normalize(entry.getKey());
            String expected = normalize(entry.getValue());
            if (expected == null) {
                continue;
            }
            if (actual == null || actual.isEmpty()) {
                return false;
            }
            if (key == null) {
                // Free-text specification query matches any key or value containing expected text.
                boolean anyMatch = actual.entrySet().stream()
                        .anyMatch(spec -> containsIgnoreCase(spec.getKey(), expected)
                                || containsIgnoreCase(spec.getValue(), expected));
                if (!anyMatch) {
                    return false;
                }
            } else {
                boolean keyValueMatch = actual.entrySet().stream()
                        .anyMatch(spec -> containsIgnoreCase(spec.getKey(), key)
                                && containsIgnoreCase(spec.getValue(), expected));
                if (!keyValueMatch) {
                    return false;
                }
            }
        }
        return true;
    }

    private static String normalize(String value) {
        if (value == null) {
            return null;
        }
        String stripped = value.strip();
        return stripped.isEmpty() ? null : stripped.toLowerCase(Locale.ROOT);
    }

    private static boolean containsIgnoreCase(String field, String needleLower) {
        return field != null && field.toLowerCase(Locale.ROOT).contains(needleLower);
    }
}
