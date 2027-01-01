package vn.edu.qnu.toolstore.product.service;

import java.time.Instant;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.salespointframework.catalog.Product;
import org.salespointframework.catalog.Product.ProductIdentifier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import vn.edu.qnu.toolstore.inventory.InventoryProductLookup;
import vn.edu.qnu.toolstore.product.ProductCatalogService;
import vn.edu.qnu.toolstore.product.ProductNotFoundException;
import vn.edu.qnu.toolstore.product.ProductSnapshot;
import vn.edu.qnu.toolstore.product.domain.ToolProduct;
import vn.edu.qnu.toolstore.product.repository.ToolProductCatalog;

@Service
class ProductCatalogServiceImpl implements ProductCatalogService, InventoryProductLookup {

    static final Comparator<ProductIdentifier> PRODUCT_LOCK_ORDER =
            Comparator.comparing(ProductIdentifier::toString);

    private final ToolProductCatalog catalog;
    private final PriceService pricing;

    ProductCatalogServiceImpl(ToolProductCatalog catalog, PriceService pricing) {
        this.catalog = catalog;
        this.pricing = pricing;
    }

    @Override
    @Transactional(readOnly = true)
    public Product getProduct(ProductIdentifier pid) {
        return requireProduct(pid);
    }

    @Override
    @Transactional(readOnly = true)
    public boolean isActive(ProductIdentifier pid) {
        return requireProduct(pid).isActive();
    }

    @Override
    @Transactional(readOnly = true)
    public ProductSnapshot getSaleProduct(ProductIdentifier pid, Instant asOf) {
        Objects.requireNonNull(asOf, "asOf must not be null");
        var product = requireProduct(pid);
        long priceVnd = pricing.resolveForProduct(product, asOf);
        return new ProductSnapshot(product.getId(), product.getSku(), product.getName(), product.getStatus(),
                priceVnd, asOf);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void lockProducts(List<ProductIdentifier> ids) {
        if (ids == null || ids.isEmpty()) {
            throw new IllegalArgumentException("Product identifier list must not be null or empty");
        }
        var seen = new HashSet<ProductIdentifier>(ids.size());
        for (var id : ids) {
            if (id == null) {
                throw new IllegalArgumentException("Product identifier must not be null");
            }
            if (!seen.add(id)) {
                throw new IllegalArgumentException("Duplicate product identifier in lockProducts: " + id);
            }
        }
        for (var id : ids.stream().sorted(PRODUCT_LOCK_ORDER).toList()) {
            catalog.lockById(id).orElseThrow(() -> new ProductNotFoundException(id));
        }
    }

    /** Cung cấp dữ liệu Catalog tối thiểu cho INV, không đọc dữ liệu tồn kho. */
    @Override
    @Transactional(readOnly = true)
    public List<ProductInfo> listProducts() {
        return catalog.findAll().stream().map(ProductCatalogServiceImpl::toInventoryProduct).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<ProductInfo> findProduct(ProductIdentifier pid) {
        return catalog.findById(Objects.requireNonNull(pid)).map(ProductCatalogServiceImpl::toInventoryProduct);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<ProductInfo> lockProduct(ProductIdentifier pid) {
        return catalog.lockById(Objects.requireNonNull(pid)).map(ProductCatalogServiceImpl::toInventoryProduct);
    }

    private static ProductInfo toInventoryProduct(ToolProduct product) {
        return new ProductInfo(product.getId(), product.getSku(), product.getName(), product.isActive());
    }

    private ToolProduct requireProduct(ProductIdentifier pid) {
        if (pid == null) {
            throw new IllegalArgumentException("Product identifier must not be null");
        }
        return catalog.findById(pid).orElseThrow(() -> new ProductNotFoundException(pid));
    }
}
