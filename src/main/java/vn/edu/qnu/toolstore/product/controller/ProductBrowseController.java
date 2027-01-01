package vn.edu.qnu.toolstore.product.controller;

import jakarta.servlet.http.HttpServletResponse;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.salespointframework.catalog.Product.ProductIdentifier;
import org.springframework.core.io.Resource;
import org.springframework.dao.DataAccessException;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.TransactionException;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import vn.edu.qnu.toolstore.account.AccountAccessService;
import vn.edu.qnu.toolstore.account.domain.AccountRoles;
import vn.edu.qnu.toolstore.product.ProductNotFoundException;
import vn.edu.qnu.toolstore.product.ProductStatus;
import vn.edu.qnu.toolstore.product.dto.ProductFilter;
import vn.edu.qnu.toolstore.product.service.ProductBrowseService;

@Controller
@RequestMapping(ProductWebSupport.PATH)
class ProductBrowseController {

    private static final Map<String, String> DETAIL_MESSAGES = Map.of(
            "created", "Đã tạo sản phẩm; tồn ban đầu 0, ngưỡng cảnh báo mặc định 5.",
            "updated", "Đã lưu thông tin; SKU, giá, tồn kho và lịch sử không thay đổi.",
            "deactivated", "Đã ngừng kinh doanh; số lượng tồn và ngưỡng được giữ nguyên.",
            "activated", "Kích hoạt sản phẩm thành công; cảnh báo tồn được đánh giá theo tồn hiện hành.");

    private final AccountAccessService access;
    private final ProductBrowseService browse;

    ProductBrowseController(AccountAccessService access, ProductBrowseService browse) {
        this.access = access;
        this.browse = browse;
    }

    @GetMapping
    String list(@RequestParam(required = false) String keyword,
            @RequestParam(required = false) String toolType,
            @RequestParam(required = false) String usage,
            @RequestParam(required = false) String dimension,
            @RequestParam(required = false) String spec,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) Boolean advanced,
            Model model) {
        var account = access.requireCurrentAccount();
        ProductWebSupport.populateLayout(model, account);
        boolean canManage = AccountRoles.allows(account.role(), AccountRoles.MANAGER);
        ProductStatus parsedStatus = canManage ? parseStatus(status) : null;
        Map<String, String> specCriteria = (spec == null || spec.isBlank()) ? Map.of() : Map.of("", spec.strip());
        var filter = new ProductFilter(keyword, toolType, usage, dimension, specCriteria, parsedStatus);
        var items = browse.search(filter);

        boolean showAdvanced = Boolean.TRUE.equals(advanced)
                || hasText(toolType) || hasText(usage) || hasText(dimension) || hasText(spec);
        model.addAttribute("products", items);
        model.addAttribute("keyword", keyword == null ? "" : keyword);
        model.addAttribute("toolType", toolType == null ? "" : toolType);
        model.addAttribute("usage", usage == null ? "" : usage);
        model.addAttribute("dimension", dimension == null ? "" : dimension);
        model.addAttribute("spec", spec == null ? "" : spec);
        model.addAttribute("status", parsedStatus == null ? "" : parsedStatus.name());
        model.addAttribute("showAdvanced", showAdvanced);
        model.addAttribute("hasFilters", hasText(keyword) || hasText(toolType) || hasText(usage)
                || hasText(dimension) || hasText(spec) || parsedStatus != null);
        return "product/list";
    }

    @GetMapping("/{id}")
    String detail(@PathVariable String id, @RequestParam(required = false) String done, Model model) {
        var account = access.requireCurrentAccount();
        ProductWebSupport.populateLayout(model, account);
        var view = browse.getDetail(ProductIdentifier.of(id));
        model.addAttribute("view", view);
        if (done != null && DETAIL_MESSAGES.containsKey(done)) {
            model.addAttribute("message", DETAIL_MESSAGES.get(done));
        }
        return "product/detail";
    }

    @GetMapping("/{id}/image")
    ResponseEntity<Resource> image(@PathVariable String id) {
        var stored = browse.loadImage(ProductIdentifier.of(id));
        return ResponseEntity.ok()
                .contentType(stored.mediaType())
                .cacheControl(CacheControl.maxAge(1, TimeUnit.HOURS).cachePrivate())
                .body(stored.resource());
    }

    @ExceptionHandler(ProductNotFoundException.class)
    String notFound(Model model, HttpServletResponse response) {
        response.setStatus(HttpStatus.NOT_FOUND.value());
        var account = access.requireCurrentAccount();
        ProductWebSupport.populateLayout(model, account);
        model.addAttribute("problem", "Không tìm thấy sản phẩm trong phạm vi truy cập.");
        model.addAttribute("products", java.util.List.of());
        model.addAttribute("keyword", "");
        model.addAttribute("toolType", "");
        model.addAttribute("usage", "");
        model.addAttribute("dimension", "");
        model.addAttribute("spec", "");
        model.addAttribute("status", "");
        model.addAttribute("showAdvanced", false);
        model.addAttribute("hasFilters", false);
        return "product/list";
    }

    @ExceptionHandler({DataAccessException.class, TransactionException.class})
    String unavailable(HttpServletResponse response) {
        response.setStatus(HttpServletResponse.SC_SERVICE_UNAVAILABLE);
        return "product/unavailable";
    }

    private static ProductStatus parseStatus(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return ProductStatus.valueOf(raw.strip().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Trạng thái lọc không hợp lệ.");
        }
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
