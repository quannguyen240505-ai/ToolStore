package vn.edu.qnu.toolstore.product.service;

import java.util.Map;
import java.util.Objects;
import org.salespointframework.catalog.Product.ProductIdentifier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.edu.qnu.toolstore.account.AccountAccessService;
import vn.edu.qnu.toolstore.account.AccountRoles;
import vn.edu.qnu.toolstore.inventory.InventoryStockAccess;
import vn.edu.qnu.toolstore.product.ProductStatus;
import vn.edu.qnu.toolstore.product.domain.ToolProduct;
import vn.edu.qnu.toolstore.product.dto.EditProductCommand;
import vn.edu.qnu.toolstore.product.dto.NewProductCommand;
import vn.edu.qnu.toolstore.product.repository.ToolProductCatalog;

@Service
public class ProductAdminService {

    private final ToolProductCatalog catalog;
    private final InventoryStockAccess stock;
    private final ProductImageStorage images;
    private final AccountAccessService access;
    private final ProductInputValidator validator;

    ProductAdminService(ToolProductCatalog catalog, InventoryStockAccess stock, ProductImageStorage images,
            AccountAccessService access, ProductInputValidator validator) {
        this.catalog = catalog;
        this.stock = stock;
        this.images = images;
        this.access = access;
        this.validator = validator;
    }

    @Transactional
    public ProductIdentifier create(NewProductCommand cmd) {
        var actor = access.requireRole(AccountRoles.MANAGER);
        access.recheckForWrite(actor);
        var input = validator.validateCreate(cmd);
        if (catalog.existsBySkuIgnoreCase(input.sku())) {
            throw new ProductValidationException(Map.of("sku", "SKU đã tồn tại."));
        }

        String stagedPath = images.stage(cmd.image());
        images.deleteOrphanOnRollback(stagedPath);
        var product = new ToolProduct(input.sku(), input.name(), input.initialPriceVnd(), input.toolType(),
                input.unit(), input.usage(), stagedPath, input.brand(), input.description(), input.dimension(),
                input.specifications(), input.status());
        var saved = catalog.save(product);
        stock.initializeStock(saved);
        return saved.getId();
    }

    @Transactional
    public void update(ProductIdentifier pid, EditProductCommand cmd) {
        var product = lockProductForWrite(pid);
        var input = validator.validateEdit(cmd);

        String replacementPath = null;
        String previousPath = product.getImagePath();
        if (cmd.image() != null && !cmd.image().isEmpty()) {
            replacementPath = images.stage(cmd.image());
            images.deleteOrphanOnRollback(replacementPath);
        }

        product.updateInfo(input.name(), input.toolType(), input.unit(), input.usage(), replacementPath,
                input.brand(), input.description(), input.dimension(), input.specifications());
        catalog.save(product);
        if (replacementPath != null) {
            images.deleteReplacedAfterCommit(previousPath);
        }
    }

    @Transactional
    public void changeStatus(ProductIdentifier pid, ProductStatus targetStatus) {
        Objects.requireNonNull(targetStatus, "targetStatus must not be null");
        var product = lockProductForWrite(pid);
        if (product.getStatus() == targetStatus) {
            String message = targetStatus == ProductStatus.ACTIVE
                    ? "Sản phẩm đang ở trạng thái kinh doanh. Vui lòng tải lại trang."
                    : "Sản phẩm đã ngừng kinh doanh. Vui lòng tải lại trang.";
            throw new ProductStateException(message, false);
        }
        product.changeStatus(targetStatus);
        catalog.save(product);
    }

    private ToolProduct lockProductForWrite(ProductIdentifier pid) {
        var actor = access.requireRole(AccountRoles.MANAGER);
        // Lock order: Account (ACC) -> Product (PRD).
        access.recheckForWrite(actor);
        if (pid == null) {
            throw missingProduct();
        }
        return catalog.lockById(pid).orElseThrow(ProductAdminService::missingProduct);
    }

    private static ProductStateException missingProduct() {
        return new ProductStateException("Không tìm thấy sản phẩm.", true);
    }
}
