package vn.edu.qnu.toolstore.product.controller;

import jakarta.servlet.http.HttpServletResponse;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import org.salespointframework.catalog.Product.ProductIdentifier;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.TransactionException;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import vn.edu.qnu.toolstore.account.AccountAccessService;
import vn.edu.qnu.toolstore.account.domain.AccountRoles;
import vn.edu.qnu.toolstore.product.ProductNotFoundException;
import vn.edu.qnu.toolstore.product.service.PriceService;
import vn.edu.qnu.toolstore.product.service.ProductBrowseService;
import vn.edu.qnu.toolstore.product.service.ProductValidationException;

/** Controller xử lý luồng xem và cập nhật giá bán sản phẩm cho OWNER/MANAGER. */
@Controller
@RequestMapping(ProductWebSupport.PATH)
class PriceController {

    private final AccountAccessService access;
    private final PriceService pricing;
    private final ProductBrowseService browse;

    PriceController(AccountAccessService access, PriceService pricing, ProductBrowseService browse) {
        this.access = access;
        this.pricing = pricing;
        this.browse = browse;
    }

    @GetMapping("/{id}/price")
    String quote(@PathVariable String id, Model model) {
        var account = access.requireRole(AccountRoles.MANAGER);
        ProductWebSupport.populateLayout(model, account);
        var pid = ProductIdentifier.of(id);
        model.addAttribute("view", browse.getDetail(pid));
        model.addAttribute("priceView", pricing.quote(pid));
        model.addAttribute("dialog", "price");
        model.addAttribute("priceInput", "");
        return "product/detail";
    }

    @PostMapping("/{id}/price")
    String setPrice(@PathVariable String id, @RequestParam Map<String, String> fields, Model model,
            HttpServletResponse response) {
        var account = access.requireRole(AccountRoles.MANAGER);
        requireFields(fields, "price");
        var pid = ProductIdentifier.of(id);
        var rawPrice = fields.get("price");
        try {
            pricing.schedulePrice(pid, parseDecimal(rawPrice));
            return "redirect:" + ProductWebSupport.PATH + "/" + id + "?done=priced";
        } catch (ProductValidationException ex) {
            response.setStatus(HttpStatus.BAD_REQUEST.value());
            ProductWebSupport.populateLayout(model, account);
            model.addAttribute("view", browse.getDetail(pid));
            model.addAttribute("priceView", pricing.quote(pid));
            model.addAttribute("dialog", "price");
            model.addAttribute("priceInput", rawPrice == null ? "" : rawPrice);
            model.addAttribute("priceError", ex.errors().getOrDefault("price", "Giá bán phải là số nguyên dương VND."));
            return "product/detail";
        }
    }

    @ExceptionHandler(ProductNotFoundException.class)
    String notFound(Model model, HttpServletResponse response) {
        response.setStatus(HttpStatus.NOT_FOUND.value());
        var account = access.requireRole(AccountRoles.MANAGER);
        ProductWebSupport.populateLayout(model, account);
        model.addAttribute("problem", "Không tìm thấy sản phẩm.");
        model.addAttribute("products", browse.search(null));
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

    @ExceptionHandler(ResponseStatusException.class)
    String invalidRequest(ResponseStatusException exception, Model model, HttpServletResponse response) {
        response.setStatus(exception.getStatusCode().value());
        var account = access.requireRole(AccountRoles.MANAGER);
        ProductWebSupport.populateLayout(model, account);
        model.addAttribute("problem", "Yêu cầu không hợp lệ. Vui lòng thực hiện lại thao tác.");
        model.addAttribute("products", browse.search(null));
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

    private static BigDecimal parseDecimal(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String trimmed = raw.strip();
        if (trimmed.length() > 64) {
            return null;
        }
        try {
            return new BigDecimal(trimmed);
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private static void requireFields(Map<String, String> fields, String... allowed) {
        var allowedFields = List.of(allowed);
        if (fields.keySet().stream().anyMatch(field -> !"_csrf".equals(field) && !allowedFields.contains(field))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
    }
}
