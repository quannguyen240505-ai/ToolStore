package vn.edu.qnu.toolstore.product.controller;

import jakarta.servlet.http.HttpServletResponse;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.salespointframework.catalog.Product.ProductIdentifier;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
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
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import vn.edu.qnu.toolstore.account.AccountAccessService;
import vn.edu.qnu.toolstore.account.domain.AccountRoles;
import vn.edu.qnu.toolstore.product.ProductNotFoundException;
import vn.edu.qnu.toolstore.product.ProductStatus;
import vn.edu.qnu.toolstore.product.dto.EditProductCommand;
import vn.edu.qnu.toolstore.product.dto.NewProductCommand;
import vn.edu.qnu.toolstore.product.service.PriceService;
import vn.edu.qnu.toolstore.product.service.ProductAdminService;
import vn.edu.qnu.toolstore.product.service.ProductBrowseService;
import vn.edu.qnu.toolstore.product.service.ProductStateException;
import vn.edu.qnu.toolstore.product.service.ProductValidationException;

@Controller
@RequestMapping(ProductWebSupport.PATH)
class ProductAdminController {

    private final AccountAccessService access;
    private final ProductAdminService admin;
    private final ProductBrowseService browse;
    private final PriceService pricing;

    ProductAdminController(AccountAccessService access, ProductAdminService admin, ProductBrowseService browse,
            PriceService pricing) {
        this.access = access;
        this.admin = admin;
        this.browse = browse;
        this.pricing = pricing;
    }

    @GetMapping("/new")
    String newProductForm(Model model) {
        var account = access.requireRole(AccountRoles.MANAGER);
        ProductWebSupport.populateLayout(model, account);
        model.addAttribute("editMode", false);
        model.addAttribute("fields", Map.of("status", ProductStatus.ACTIVE.name()));
        return "product/form";
    }

    @PostMapping
    String create(@RequestParam Map<String, String> fields,
            @RequestParam(name = "image", required = false) MultipartFile image,
            Model model, HttpServletResponse response) {
        var account = access.requireRole(AccountRoles.MANAGER);
        requireFields(fields, "sku", "name", "toolType", "unit", "usage", "brand", "dimension",
                "description", "specifications", "initialPrice", "status");
        try {
            var specs = ProductWebSupport.parseSpecificationsText(fields.get("specifications"));
            var status = parseStatus(fields.get("status"));
            var initialPrice = parseDecimal(fields.get("initialPrice"));
            var cmd = new NewProductCommand(fields.get("sku"), fields.get("name"), fields.get("toolType"),
                    fields.get("unit"), fields.get("usage"), image, fields.get("brand"), fields.get("description"),
                    fields.get("dimension"), specs, status, initialPrice);
            var id = admin.create(cmd);
            return "redirect:" + ProductWebSupport.PATH + "/" + id + "?done=created";
        } catch (ProductValidationException ex) {
            return invalidCreateForm(account, fields, ex.errors(), model, response);
        } catch (DataIntegrityViolationException ex) {
            if (isDuplicateKey(ex)) {
                return invalidCreateForm(account, fields, Map.of("sku", "SKU đã tồn tại."), model, response);
            }
            throw ex;
        }
    }

    private String invalidCreateForm(vn.edu.qnu.toolstore.account.AccountContext account, Map<String, String> fields,
            Map<String, String> errors, Model model, HttpServletResponse response) {
        response.setStatus(HttpStatus.BAD_REQUEST.value());
        ProductWebSupport.populateLayout(model, account);
        model.addAttribute("editMode", false);
        model.addAttribute("fields", fields);
        model.addAttribute("errors", errors);
        return "product/form";
    }

    private static boolean isDuplicateKey(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof SQLException sql && sql.getErrorCode() == 1062) {
                return true;
            }
        }
        return false;
    }

    @GetMapping("/{id}/edit")
    String editProductForm(@PathVariable String id, Model model) {
        var account = access.requireRole(AccountRoles.MANAGER);
        ProductWebSupport.populateLayout(model, account);
        var view = browse.getDetail(ProductIdentifier.of(id));
        model.addAttribute("editMode", true);
        model.addAttribute("view", view);
        model.addAttribute("fields", toEditFields(view));
        return "product/form";
    }

    @PostMapping("/{id}/edit")
    String update(@PathVariable String id, @RequestParam Map<String, String> fields,
            @RequestParam(name = "image", required = false) MultipartFile image,
            Model model, HttpServletResponse response) {
        var account = access.requireRole(AccountRoles.MANAGER);
        requireFields(fields, "name", "toolType", "unit", "usage", "brand", "dimension",
                "description", "specifications");
        var pid = ProductIdentifier.of(id);
        try {
            var specs = ProductWebSupport.parseSpecificationsText(fields.get("specifications"));
            var cmd = new EditProductCommand(fields.get("name"), fields.get("toolType"), fields.get("unit"),
                    fields.get("usage"), image, fields.get("brand"), fields.get("description"),
                    fields.get("dimension"), specs);
            admin.update(pid, cmd);
            return "redirect:" + ProductWebSupport.PATH + "/" + id + "?done=updated";
        } catch (ProductValidationException ex) {
            response.setStatus(HttpStatus.BAD_REQUEST.value());
            ProductWebSupport.populateLayout(model, account);
            model.addAttribute("editMode", true);
            model.addAttribute("view", browse.getDetail(pid));
            model.addAttribute("fields", fields);
            model.addAttribute("errors", ex.errors());
            return "product/form";
        }
    }

    @GetMapping("/{id}/{action:deactivate|activate}")
    String statusDialog(@PathVariable String id, @PathVariable String action, Model model) {
        var account = access.requireRole(AccountRoles.MANAGER);
        ProductWebSupport.populateLayout(model, account);
        var pid = ProductIdentifier.of(id);
        model.addAttribute("view", browse.getDetail(pid));
        model.addAttribute("priceView", pricing.quote(pid));
        model.addAttribute("dialog", action);
        return "product/detail";
    }

    @PostMapping("/{id}/{action:deactivate|activate}")
    String changeStatus(@PathVariable String id, @PathVariable String action,
            @RequestParam Map<String, String> fields) {
        access.requireRole(AccountRoles.MANAGER);
        requireFields(fields);
        var pid = ProductIdentifier.of(id);
        var target = "activate".equals(action) ? ProductStatus.ACTIVE : ProductStatus.INACTIVE;
        admin.changeStatus(pid, target);
        return "redirect:" + ProductWebSupport.PATH + "/" + id + "?done="
                + ("activate".equals(action) ? "activated" : "deactivated");
    }

    @ExceptionHandler(ProductStateException.class)
    String productState(ProductStateException exception, Model model, HttpServletResponse response) {
        response.setStatus(exception.targetMissing() ? HttpStatus.NOT_FOUND.value() : HttpStatus.CONFLICT.value());
        var account = access.requireRole(AccountRoles.MANAGER);
        ProductWebSupport.populateLayout(model, account);
        model.addAttribute("problem", exception.getMessage());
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

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    String fileTooLarge(Model model, HttpServletResponse response) {
        response.setStatus(HttpStatus.BAD_REQUEST.value());
        var account = access.requireRole(AccountRoles.MANAGER);
        ProductWebSupport.populateLayout(model, account);
        model.addAttribute("problem", "Kích thước ảnh vượt giới hạn tối đa 1 MB.");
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

    private static Map<String, String> toEditFields(vn.edu.qnu.toolstore.product.dto.ProductView view) {
        var map = new LinkedHashMap<String, String>();
        map.put("name", view.product().name());
        map.put("toolType", view.toolType());
        map.put("unit", view.unit());
        map.put("usage", view.usage());
        map.put("brand", view.brand() == null ? "" : view.brand());
        map.put("dimension", view.dimension() == null ? "" : view.dimension());
        map.put("description", view.description() == null ? "" : view.description());
        map.put("specifications", ProductWebSupport.formatSpecificationsText(view.specifications()));
        return map;
    }

    private static ProductStatus parseStatus(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return ProductStatus.valueOf(raw.strip().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    private static BigDecimal parseDecimal(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return new BigDecimal(raw.strip());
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
